package com.iam.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iam.client.dingtalk.DingTalkRateLimit;
import com.iam.client.dingtalk.DingTalkUserListPage;
import com.iam.common.BusinessException;
import com.iam.config.DingTalkProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DingTalkClientRateLimitTest {

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final String RATE_LIMITED = """
			{"errcode":88,"errmsg":"ding talk error[subcode=90002,submsg=您的服务器调用钉钉开放平台当前接口的所有请求都被暂时禁用了]",
			 "sub_code":"90002","sub_msg":"请避免在整点调用","request_id":"req-1"}
			""";
	private static final String ERRMSG_ONLY = """
			{"errcode":88,"errmsg":"ding talk error[subcode=90002,submsg=当前所有钉钉应用调用该接口次数过多，超出了该接口承受的最大qps，请求被暂时限制了，建议错开整点时刻调用该接口, apiPath(dingtalk.oapi.v2.department.listsub)]"}
			""";
	private static final String USER_PAGE = """
			{"errcode":0,"errmsg":"ok","result":{"has_more":false,"next_cursor":0,
			 "list":[{"userid":"u-1","name":"张三","leader":true,"dept_id_list":[10]}]}}
			""";

	private HttpRetryExecutor executor;
	private DingTalkProperties properties;
	private DingTalkClient client;
	private final List<Long> sleeps = new ArrayList<>();

	@BeforeEach
	void setUp() throws Exception {
		executor = mock(HttpRetryExecutor.class);
		properties = new DingTalkProperties();
		properties.setClientId("ding-app");
		properties.setClientSecret("secret");
		client = new DingTalkClient(mock(RestClient.class), properties, executor);
		client.setSleeper(sleeps::add);
		when(executor.execute(eq("dingtalk-company-access-token"), any()))
				.thenReturn(node("{\"accessToken\":\"tok\",\"expireIn\":7200}"));
	}

	private static JsonNode node(String text) throws Exception {
		return JSON.readTree(text);
	}

	@Test
	void rateLimitedCallIsRetriedWithExponentialBackoffThenSucceeds() throws Exception {
		when(executor.execute(eq("dingtalk-user-list"), any()))
				.thenReturn(node(RATE_LIMITED), node(RATE_LIMITED), node(USER_PAGE));
		AtomicInteger calls = new AtomicInteger();
		AtomicInteger throttled = new AtomicInteger();

		DingTalkUserListPage page = client.listUsersByDept(10L, 0L, 100, calls, throttled::incrementAndGet);

		assertThat(page.getUsers()).singleElement().satisfies(u -> assertThat(u.getLeader()).isTrue());
		assertThat(sleeps).containsExactly(1000L, 2000L);
		// 每次真实调用都计数、都走节流
		assertThat(calls.get()).isEqualTo(3);
		assertThat(throttled.get()).isEqualTo(3);
		verify(executor, times(3)).execute(eq("dingtalk-user-list"), any());
	}

	@Test
	void givesUpAfterMaxRetriesWithContextInMessage() throws Exception {
		properties.setOrgSyncRateLimitMaxRetries(2);
		properties.setOrgSyncRateLimitBackoffMs(500L);
		when(executor.execute(eq("dingtalk-dept-listsub"), any())).thenReturn(node(ERRMSG_ONLY));
		AtomicInteger calls = new AtomicInteger();

		assertThatThrownBy(() -> client.listSubDepartments(42L, calls, null))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("被限流")
				.hasMessageContaining("重试 2 次")
				.hasMessageContaining("dept_id=42")
				.hasMessageContaining("subcode=90002")
				.hasMessageNotContaining("tok");
		assertThat(sleeps).containsExactly(500L, 1000L);
		assertThat(calls.get()).isEqualTo(3);
	}

	@Test
	void zeroRetriesFailsOnFirstRateLimit() throws Exception {
		properties.setOrgSyncRateLimitMaxRetries(0);
		when(executor.execute(eq("dingtalk-dept-get"), any())).thenReturn(node(RATE_LIMITED));

		assertThatThrownBy(() -> client.getDepartment(1L, new AtomicInteger(), null))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("重试 0 次");
		assertThat(sleeps).isEmpty();
	}

	@Test
	void otherErrorsAreNotRetried() throws Exception {
		when(executor.execute(eq("dingtalk-user-list"), any()))
				.thenReturn(node("{\"errcode\":60003,\"errmsg\":\"部门不存在\"}"));

		assertThatThrownBy(() -> client.listUsersByDept(10L, 0L, 100, new AtomicInteger(), null))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("errcode=60003");
		assertThat(sleeps).isEmpty();
		verify(executor, times(1)).execute(eq("dingtalk-user-list"), any());
	}

	@Test
	void waitsUntilLimitEndWhenErrmsgSaysSo() throws Exception {
		JsonNode resp = node("""
				{"errcode":88,"errmsg":"ding talk error[subcode=90002,submsg=...从 2026-11-19 20:30:00 到 2026-11-19 20:30:00 请求总次数超过 1200 次, 限制将在 2026-11-19 20:30:05 结束.]"}
				""");
		Instant now = ZonedDateTime.of(2026, 11, 19, 20, 30, 0, 0, ZoneId.of("Asia/Shanghai")).toInstant();

		assertThat(DingTalkRateLimit.limitEndsAt(resp)).contains(now.plusSeconds(5));
		// 结束时间比退避更晚：等到结束 + 200ms
		assertThat(DingTalkRateLimit.waitMs(resp, 1000L, now)).isEqualTo(5200L);
		// 退避更长：按退避
		assertThat(DingTalkRateLimit.waitMs(resp, 8000L, now)).isEqualTo(8000L);
		// 结束时间已过或解析不了：按退避
		assertThat(DingTalkRateLimit.waitMs(resp, 1000L, now.plusSeconds(60))).isEqualTo(1000L);
		assertThat(DingTalkRateLimit.waitMs(node(RATE_LIMITED), 2000L, now)).isEqualTo(2000L);
		// 异常的远期时间最多等 30 秒
		assertThat(DingTalkRateLimit.waitMs(resp, 1000L, now.minusSeconds(3600))).isEqualTo(30_000L);
	}

	@Test
	void recognizesDocumentedRateLimitCodes() throws Exception {
		assertThat(DingTalkRateLimit.isRateLimited(node(RATE_LIMITED))).isTrue();
		assertThat(DingTalkRateLimit.isRateLimited(node("{\"errcode\":90002}"))).isTrue();
		assertThat(DingTalkRateLimit.isRateLimited(node("{\"errcode\":90018}"))).isTrue();
		assertThat(DingTalkRateLimit.isRateLimited(node("{\"errcode\":88,\"sub_code\":\"90006\"}"))).isTrue();
		assertThat(DingTalkRateLimit.isRateLimited(node("{\"errcode\":88,\"sub_code\":\"40014\"}"))).isFalse();
		// 2026-11-19 实测：子码只写在 errmsg 里，没有 sub_code 字段
		assertThat(DingTalkRateLimit.isRateLimited(node(ERRMSG_ONLY))).isTrue();
		assertThat(DingTalkRateLimit.isRateLimited(node(
				"{\"errcode\":88,\"errmsg\":\"ding talk error[subcode=40014,submsg=不合法的access_token]\"}"))).isFalse();
		assertThat(DingTalkRateLimit.isRateLimited(node("{\"errcode\":0}"))).isFalse();
		assertThat(DingTalkRateLimit.isRateLimited(null)).isFalse();
		assertThat(DingTalkRateLimit.describe(node(RATE_LIMITED)))
				.contains("errcode=88").contains("sub_code=90002").contains("request_id=req-1");
	}
}
