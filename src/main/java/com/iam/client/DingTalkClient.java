package com.iam.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.iam.client.dingtalk.DingTalkDeptInfo;
import com.iam.client.dingtalk.DingTalkMobileLookup;
import com.iam.client.dingtalk.DingTalkOrgUserInfo;
import com.iam.client.dingtalk.DingTalkRateLimit;
import com.iam.client.dingtalk.DingTalkUserListPage;
import com.iam.client.dingtalk.DingTalkUserProfile;
import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.DingTalkProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

@Slf4j
@Component
@RequiredArgsConstructor
public class DingTalkClient {

	public static final String PROVIDER = "DINGTALK";
	public static final String AUTHORIZE_PATH = "/oauth2/auth";
	public static final String USER_ACCESS_TOKEN_PATH = "/v1.0/oauth2/userAccessToken";
	public static final String CURRENT_USER_PATH = "/v1.0/contact/users/me";
	public static final String ACCESS_TOKEN_PATH = "/v1.0/oauth2/accessToken";
	public static final String USER_BY_MOBILE_PATH = "/topapi/v2/user/getbymobile";
	public static final String USER_GET_PATH = "/topapi/v2/user/get";
	public static final String DEPARTMENT_LIST_SUB_PATH = "/topapi/v2/department/listsub";
	public static final String DEPARTMENT_GET_PATH = "/topapi/v2/department/get";
	public static final String USER_LIST_PATH = "/topapi/v2/user/list";
	public static final String ACCESS_TOKEN_HEADER = "x-acs-dingtalk-access-token";
	/** 钉钉根部门 id。 */
	public static final long ROOT_DEPT_ID = 1L;

	private final RestClient httpRestClient;
	private final DingTalkProperties properties;
	private final HttpRetryExecutor httpRetryExecutor;

	/** 进程内缓存企业 access_token，减少 token 接口调用。 */
	private final Object tokenLock = new Object();
	private volatile String cachedAccessToken;
	private volatile long cachedAccessTokenExpireAtMs;

	/** 限流退避用的等待；单测里替换掉，避免真的 sleep。 */
	private Sleeper sleeper = Thread::sleep;

	@FunctionalInterface
	interface Sleeper {
		void sleep(long millis) throws InterruptedException;
	}

	/** 包内可见便于单测。 */
	void setSleeper(Sleeper sleeper) {
		this.sleeper = sleeper;
	}

	public DingTalkUserProfile resolveUserByCode(String authCode) {
		if (!StringUtils.hasText(authCode)) {
			throw BusinessException.badRequest("缺少钉钉授权码 authCode");
		}
		JsonNode tokenResponse = httpRetryExecutor.execute("dingtalk-user-access-token",
				() -> httpRestClient.post()
						.uri(properties.normalizedApiBaseUrl() + USER_ACCESS_TOKEN_PATH)
						.contentType(MediaType.APPLICATION_JSON)
						.accept(MediaType.APPLICATION_JSON)
						.body(Map.of(
								"clientId", properties.getClientId(),
								"clientSecret", properties.getClientSecret(),
								"code", authCode.trim(),
								"grantType", "authorization_code"))
						.retrieve()
						.body(JsonNode.class));
		String accessToken = text(tokenResponse, "accessToken");
		if (!StringUtils.hasText(accessToken)) {
			throw new BusinessException(ErrorCodes.INTERNAL, "钉钉换取用户访问令牌失败");
		}

		JsonNode profile = httpRetryExecutor.execute("dingtalk-current-user",
				() -> httpRestClient.get()
						.uri(properties.normalizedApiBaseUrl() + CURRENT_USER_PATH)
						.header(ACCESS_TOKEN_HEADER, accessToken)
						.accept(MediaType.APPLICATION_JSON)
						.retrieve()
						.body(JsonNode.class));
		String unionId = text(profile, "unionId");
		String openId = text(profile, "openId");
		String subject = StringUtils.hasText(unionId) ? unionId : openId;
		if (!StringUtils.hasText(subject)) {
			throw new BusinessException(ErrorCodes.INTERNAL, "钉钉用户信息缺少 unionId/openId");
		}
		return new DingTalkUserProfile(
				subject.trim(),
				trimToNull(unionId),
				trimToNull(openId),
				trimToNull(text(profile, "nick")),
				trimToNull(text(profile, "email")),
				trimToNull(text(profile, "mobile")));
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node == null ? null : node.get(field);
		return value == null || value.isNull() ? null : value.asText(null);
	}

	private static String trimToNull(String value) {
		return StringUtils.hasText(value) ? value.trim() : null;
	}

	/** 企业内部接口：取企业访问令牌（access_token），带简单 TTL 缓存。 */
	public String getCompanyAccessToken() {
		long now = System.currentTimeMillis();
		String cached = cachedAccessToken;
		if (StringUtils.hasText(cached) && now < cachedAccessTokenExpireAtMs) {
			return cached;
		}
		synchronized (tokenLock) {
			now = System.currentTimeMillis();
			if (StringUtils.hasText(cachedAccessToken) && now < cachedAccessTokenExpireAtMs) {
				return cachedAccessToken;
			}
			JsonNode tokenResponse = httpRetryExecutor.execute("dingtalk-company-access-token",
					() -> httpRestClient.post()
							.uri(properties.normalizedApiBaseUrl() + ACCESS_TOKEN_PATH)
							.contentType(MediaType.APPLICATION_JSON)
							.accept(MediaType.APPLICATION_JSON)
							.body(Map.of(
									"appKey", properties.getClientId(),
									"appSecret", properties.getClientSecret()))
							.retrieve()
							.body(JsonNode.class));
			String accessToken = text(tokenResponse, "accessToken");
			if (!StringUtils.hasText(accessToken)) {
				throw new BusinessException(ErrorCodes.INTERNAL, "钉钉企业访问令牌获取失败");
			}
			long expireIn = tokenResponse.path("expireIn").asLong(7200L);
			cachedAccessToken = accessToken.trim();
			// 提前 5 分钟过期，避免边界失败
			cachedAccessTokenExpireAtMs = now + Math.max(60L, expireIn - 300L) * 1000L;
			return cachedAccessToken;
		}
	}

	/** topapi 返回体校验：errcode 非 0 抛错。 */
	private static JsonNode requireTopApiOk(JsonNode response, String operation) {
		int errcode = response == null ? -1 : response.path("errcode").asInt(-1);
		if (errcode != 0) {
			String errmsg = response == null ? "" : response.path("errmsg").asText("");
			throw new BusinessException(ErrorCodes.INTERNAL, "钉钉" + operation + "失败: " + errmsg + " (errcode=" + errcode + ")");
		}
		return response.path("result");
	}

	/** 管理台用：按手机号查钉钉用户，取 unionId（及 email/mobile/name）。 */
	public DingTalkMobileLookup resolveByMobile(String mobile) {
		if (!StringUtils.hasText(mobile)) {
			throw BusinessException.badRequest("请输入手机号");
		}
		if (!StringUtils.hasText(properties.getClientId()) || !StringUtils.hasText(properties.getClientSecret())) {
			throw new BusinessException(ErrorCodes.INTERNAL, "钉钉未配置 clientId/clientSecret");
		}
		String accessToken = getCompanyAccessToken();

		JsonNode byMobile = httpRetryExecutor.execute("dingtalk-user-by-mobile",
				() -> httpRestClient.post()
						.uri(properties.normalizedOapiBaseUrl() + USER_BY_MOBILE_PATH
								+ "?access_token=" + accessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.accept(MediaType.APPLICATION_JSON)
						.body(Map.of("mobile", mobile.trim()))
						.retrieve()
						.body(JsonNode.class));
		JsonNode mobileResult = requireTopApiOk(byMobile, "查询手机号");
		String userid = text(mobileResult, "userid");
		if (!StringUtils.hasText(userid)) {
			throw BusinessException.notFound("钉钉未找到该手机号对应的用户");
		}

		JsonNode detail = httpRetryExecutor.execute("dingtalk-user-get",
				() -> httpRestClient.post()
						.uri(properties.normalizedOapiBaseUrl() + USER_GET_PATH
								+ "?access_token=" + accessToken)
						.contentType(MediaType.APPLICATION_JSON)
						.accept(MediaType.APPLICATION_JSON)
						.body(Map.of("userid", userid))
						.retrieve()
						.body(JsonNode.class));
		JsonNode detailResult = requireTopApiOk(detail, "查询用户详情");
		String unionId = trimToNull(text(detailResult, "unionid"));
		String openId = trimToNull(text(detailResult, "openid"));
		if (!StringUtils.hasText(unionId) && !StringUtils.hasText(openId)) {
			throw new BusinessException(ErrorCodes.INTERNAL, "钉钉用户缺少 unionId/openId");
		}
		return new DingTalkMobileLookup(
				unionId,
				openId,
				userid.trim(),
				trimToNull(text(detailResult, "name")),
				trimToNull(text(detailResult, "email")),
				trimToNull(text(detailResult, "mobile")));
	}

	/**
	 * 拉取子部门列表。apiCallCounter 用于同步统计；throttle 控制调用间隔。
	 */
	public List<DingTalkDeptInfo> listSubDepartments(long deptId, AtomicInteger apiCallCounter, Runnable throttle) {
		JsonNode response = callOrgApi("dingtalk-dept-listsub", "查询子部门", DEPARTMENT_LIST_SUB_PATH,
				Map.of("dept_id", deptId), "dept_id=" + deptId, apiCallCounter, throttle);
		int errcode = response == null ? -1 : response.path("errcode").asInt(-1);
		if (errcode != 0) {
			String errmsg = response == null ? "" : response.path("errmsg").asText("");
			throw new BusinessException(ErrorCodes.INTERNAL, "钉钉查询子部门失败: " + errmsg + " (errcode=" + errcode + ")");
		}
		JsonNode result = response.get("result");
		List<DingTalkDeptInfo> list = new ArrayList<>();
		if (result != null && result.isArray()) {
			for (JsonNode node : result) {
				list.add(parseDept(node));
			}
		}
		return list;
	}

	/** 查询单个部门详情（含根部门）。 */
	public DingTalkDeptInfo getDepartment(long deptId, AtomicInteger apiCallCounter, Runnable throttle) {
		JsonNode response = callOrgApi("dingtalk-dept-get", "查询部门详情", DEPARTMENT_GET_PATH,
				Map.of("dept_id", deptId), "dept_id=" + deptId, apiCallCounter, throttle);
		JsonNode result = requireTopApiOk(response, "查询部门详情");
		return parseDept(result);
	}

	/** 分页拉取部门下用户。 */
	public DingTalkUserListPage listUsersByDept(long deptId, long cursor, int size,
			AtomicInteger apiCallCounter, Runnable throttle) {
		Map<String, Object> body = new HashMap<>();
		body.put("dept_id", deptId);
		body.put("cursor", cursor);
		body.put("size", Math.min(Math.max(size, 1), 100));
		JsonNode response = callOrgApi("dingtalk-user-list", "查询部门用户", USER_LIST_PATH,
				body, "dept_id=" + deptId + " cursor=" + cursor, apiCallCounter, throttle);
		JsonNode result = requireTopApiOk(response, "查询部门用户");
		boolean hasMore = result.path("has_more").asBoolean(false);
		long nextCursor = result.path("next_cursor").asLong(0L);
		List<DingTalkOrgUserInfo> users = new ArrayList<>();
		JsonNode listNode = result.get("list");
		if (listNode != null && listNode.isArray()) {
			for (JsonNode node : listNode) {
				users.add(parseUser(node));
			}
		}
		DingTalkUserListPage page = new DingTalkUserListPage();
		page.setHasMore(hasMore);
		page.setNextCursor(nextCursor);
		page.setUsers(users);
		return page;
	}

	/** 包内可见便于单测。 */
	static DingTalkDeptInfo parseDept(JsonNode node) {
		DingTalkDeptInfo info = new DingTalkDeptInfo();
		info.setDeptId(node.path("dept_id").asLong(0L));
		if (node.has("parent_id") && !node.get("parent_id").isNull()) {
			info.setParentId(node.path("parent_id").asLong());
		}
		String name = trimToNull(text(node, "name"));
		info.setName(name == null ? "" : name);
		info.setOrder(node.has("order") && !node.get("order").isNull()
				? node.path("order").asInt() : 0);
		// department/get 才有；listsub 不返回时保持 null，表示“未知”而不是“无主管”
		JsonNode managers = node.get("dept_manager_userid_list");
		if (managers != null && managers.isArray()) {
			info.setManagerUserids(stringIdList(managers));
		}
		return info;
	}

	/** 包内可见便于单测。 */
	static DingTalkOrgUserInfo parseUser(JsonNode node) {
		DingTalkOrgUserInfo info = new DingTalkOrgUserInfo();
		info.setUserid(trimToNull(text(node, "userid")));
		info.setUnionId(trimToNull(text(node, "unionid")));
		info.setName(trimToNull(text(node, "name")));
		info.setMobile(trimToNull(text(node, "mobile")));
		info.setEmail(trimToNull(text(node, "email")));
		info.setOrgEmail(trimToNull(text(node, "org_email")));
		info.setJobNumber(trimToNull(text(node, "job_number")));
		info.setTitle(trimToNull(text(node, "title")));
		info.setAvatar(trimToNull(text(node, "avatar")));
		info.setHiredDate(trimToNull(text(node, "hired_date")));
		if (node.has("active") && !node.get("active").isNull()) {
			info.setActive(node.path("active").asBoolean());
		}
		if (node.has("admin") && !node.get("admin").isNull()) {
			info.setAdmin(node.path("admin").asBoolean());
		}
		if (node.has("boss") && !node.get("boss").isNull()) {
			info.setBoss(node.path("boss").asBoolean());
		}
		info.setDeptIdList(longIdList(node.get("dept_id_list")));
		info.setLeaderDeptIdList(leaderDeptIds(node.get("leader_in_dept")));
		// user/list：leader = 是否为当前查询部门的主管
		if (node.has("leader") && !node.get("leader").isNull()) {
			info.setLeader(node.path("leader").asBoolean());
		}
		info.setManagerUserid(trimToNull(text(node, "manager_userid")));
		return info;
	}

	/** 字符串 id 数组，去空白、去重并保持钉钉返回顺序。 */
	private static List<String> stringIdList(JsonNode node) {
		List<String> list = new ArrayList<>();
		for (JsonNode item : node) {
			if (item == null || item.isNull()) {
				continue;
			}
			String id = trimToNull(item.asText(null));
			if (id != null && !list.contains(id)) {
				list.add(id);
			}
		}
		return list;
	}

	private static List<Long> longIdList(JsonNode node) {
		List<Long> list = new ArrayList<>();
		if (node == null || !node.isArray()) {
			return list;
		}
		for (JsonNode item : node) {
			if (item.isNumber()) {
				list.add(item.asLong());
			}
		}
		return list;
	}

	/** leader_in_dept: [{dept_id, leader}] → leader=true 的部门 id。 */
	private static List<Long> leaderDeptIds(JsonNode node) {
		List<Long> list = new ArrayList<>();
		if (node == null || !node.isArray()) {
			return list;
		}
		for (JsonNode item : node) {
			if (item.isObject() && item.path("leader").asBoolean(false)) {
				list.add(item.path("dept_id").asLong());
			}
		}
		return list;
	}

	/**
	 * 组织同步用的 topapi 调用：节流 → 调用 → 计数；钉钉返回限流码（见 {@link DingTalkRateLimit}）时
	 * 只对这一次调用按 1s、2s、4s… 指数退避重试（次数、初始等待可配；errmsg 带「限制将在 … 结束」时至少等到那一刻），
	 * 不让整次同步失败。
	 * 重试用尽仍被限流则抛错，错误信息带接口、参数、重试次数和钉钉原始返回。
	 * 非限流的错误码原样返回，由调用方按原逻辑处理。
	 */
	private JsonNode callOrgApi(String operation, String label, String path, Map<String, ?> body, String params,
			AtomicInteger apiCallCounter, Runnable throttle) {
		int maxRetries = Math.max(0, properties.getOrgSyncRateLimitMaxRetries());
		long backoffMs = Math.max(0L, properties.getOrgSyncRateLimitBackoffMs());
		for (int attempt = 0; ; attempt++) {
			throttleIfNeeded(throttle);
			String accessToken = getCompanyAccessToken();
			JsonNode response = httpRetryExecutor.execute(operation,
					() -> httpRestClient.post()
							.uri(properties.normalizedOapiBaseUrl() + path + "?access_token=" + accessToken)
							.contentType(MediaType.APPLICATION_JSON)
							.accept(MediaType.APPLICATION_JSON)
							.body(body)
							.retrieve()
							.body(JsonNode.class));
			bump(apiCallCounter);
			if (!DingTalkRateLimit.isRateLimited(response)) {
				return response;
			}
			String detail = DingTalkRateLimit.describe(response);
			if (attempt >= maxRetries) {
				log.error("DingTalk API rate limited, giving up: dingtalkApp={} operation={} path={} {} retries={} "
								+ "reason=still rate limited after retries, {}",
						properties.getClientId(), operation, path, params, attempt, detail);
				throw new BusinessException(ErrorCodes.INTERNAL, "钉钉" + label + "被限流，重试 " + attempt
						+ " 次后仍失败（" + path + " " + params + "）: " + detail);
			}
			long waitMs = DingTalkRateLimit.waitMs(response, backoffMs * (1L << Math.min(attempt, 10)), Instant.now());
			log.warn("DingTalk API rate limited, retrying: dingtalkApp={} operation={} path={} {} attempt={}/{} "
							+ "waitMs={} {}",
					properties.getClientId(), operation, path, params, attempt + 1, maxRetries, waitMs, detail);
			pause(waitMs);
		}
	}

	private void pause(long millis) {
		if (millis <= 0) {
			return;
		}
		try {
			sleeper.sleep(millis);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new BusinessException(ErrorCodes.INTERNAL, "钉钉限流退避等待被中断");
		}
	}

	private static void throttleIfNeeded(Runnable throttle) {
		if (throttle != null) {
			throttle.run();
		}
	}

	private static void bump(AtomicInteger counter) {
		if (counter != null) {
			counter.incrementAndGet();
		}
	}
}
