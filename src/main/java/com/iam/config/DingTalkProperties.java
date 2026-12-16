package com.iam.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

@Data
@ConfigurationProperties(prefix = "iam.dingtalk")
public class DingTalkProperties {

	private boolean enabled = false;
	private String authorizeBaseUrl = "https://login.dingtalk.com";
	private String apiBaseUrl = "https://api.dingtalk.com";
	private String oapiBaseUrl = "https://oapi.dingtalk.com";
	private String clientId = "";
	private String clientSecret = "";
	/** Public origin that DingTalk redirects to, normally the IAM gateway origin. */
	private String publicBaseUrl = "";
	private String redirectPath = "/api/v1/auth/sso/dingtalk/callback";
	/** Browser landing page after a successful DingTalk login. */
	private String successRedirectUrl = "";
	/** Browser landing page after a failed or cancelled DingTalk login. */
	private String errorRedirectUrl = "";
	private String defaultApp = "demo";

	/** 是否启用钉钉组织架构定时同步。 */
	private boolean orgSyncEnabled = false;
	/** 每周一北京时间 6:17：避开整点/半点（钉钉全局限流 90002 多发生在整点高峰）。 */
	private String orgSyncCron = "0 17 6 * * MON";
	private String orgSyncZone = "Asia/Shanghai";
	/** 两次钉钉通讯录 API 调用之间的间隔（毫秒），避免触发限流。 */
	private long orgSyncApiIntervalMs = 200L;
	/** 单次钉钉调用被限流（90002/90005/90006/90018）时最多重试几次；0 = 不重试。 */
	private int orgSyncRateLimitMaxRetries = 3;
	/** 限流重试的初始等待（毫秒），之后每次翻倍：1s、2s、4s。 */
	private long orgSyncRateLimitBackoffMs = 1000L;
	/** user/list 分页大小，最大 100。 */
	private int orgSyncUserPageSize = 100;
	/** 若已有 RUNNING 同步未结束超过该分钟数，允许新的同步抢占。 */
	private int orgSyncStaleRunningMinutes = 120;
	/**
	 * 镜像同步成功后是否映射到正式表 org_units / user_org_memberships（含 org_units.leader_user_id）。
	 * 默认关闭：正式表直接决定“本部门/本人负责部门”的数据范围，需确认钉钉主管配置无误后再开启。
	 */
	private boolean orgSyncFormalMappingEnabled = false;
	/** 正式表映射写入的租户 code。 */
	private String orgSyncFormalTenantCode = "demo";
	/**
	 * 管理台手动触发同步时避开整点/半点前后多少分钟（钉钉 QPS 全公司共用，整点/半点是限流高峰）；0 = 不限制。
	 * 只作用于管理台「手动触发」，不影响定时任务和原有 POST /api/v1/dingtalk/org/sync。
	 */
	private int orgSyncManualQuietMinutes = 5;

	public boolean isSsoConfigured() {
		return enabled
				&& StringUtils.hasText(clientId)
				&& StringUtils.hasText(clientSecret)
				&& StringUtils.hasText(publicBaseUrl);
	}

	/** 组织同步只需 appKey/appSecret（clientId/clientSecret）。 */
	public boolean isOrgSyncConfigured() {
		return orgSyncEnabled
				&& StringUtils.hasText(clientId)
				&& StringUtils.hasText(clientSecret);
	}

	public String normalizedAuthorizeBaseUrl() {
		return normalize(authorizeBaseUrl);
	}

	public String normalizedApiBaseUrl() {
		return normalize(apiBaseUrl);
	}

	public String normalizedOapiBaseUrl() {
		return normalize(oapiBaseUrl);
	}

	private static String normalize(String value) {
		String result = value == null ? "" : value.trim();
		while (result.endsWith("/")) {
			result = result.substring(0, result.length() - 1);
		}
		return result;
	}
}
