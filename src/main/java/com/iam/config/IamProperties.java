package com.iam.config;

import com.iam.common.EmailNormalizer;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Data
@ConfigurationProperties(prefix = "iam")
public class IamProperties {

	private List<String> platformAdminEmails = new ArrayList<>();

	/** HS256 密钥；生产禁止使用内置默认值。 */
	private String jwtSecret = "iam-dev-jwt-secret-change-me-32bytes!!";
	/** 有私钥 PEM 时自动改 RS256，供网关只拉 JWKS。 */
	private String jwtPrivateKeyPem = "";
	private String jwtPublicKeyPem = "";
	private String jwtKeyId = "iam-1";
	/** 平滑轮换公钥：支持旧密钥验签与 JWKS 双公钥下发。 */
	private String jwtPreviousPublicKeyPem = "";
	private String jwtPreviousKeyId = "iam-0";
	/** JWT iss，网关必须校验。 */
	private String issuer = "http://localhost:8010";
	/** Portal 登录默认 aud；业务票通过 exchange 换成应用 code，网关票换成 ai 或 mcp。 */
	private String defaultAudience = "portal";
	private List<String> allowedAudiences = new ArrayList<>(List.of("portal", "demo", "ai", "mcp"));
	/** 阶段 A：access 默认 30 分钟，靠 refresh 续期。 */
	private long accessTokenExpireMinutes = 30;
	private int refreshTokenExpireDays = 14;
	/** 多标签页并发刷新宽限秒数（0 表示关闭宽限，任意旧 token 重放立即全族吊销）。 */
	private int refreshReplayGraceSeconds = 15;
	private int ssoStateTtlMinutes = 10;
	private String internalApiKey = "";
	/** 兼容过渡：同时支持分域内部密钥（gateway/mcp/biz-read/biz-write）与旧单一 internal-api-key。 */
	private boolean allowLegacyInternalApiKey = true;
	private InternalScopedKeys internalScopedKeys = new InternalScopedKeys();
	/**
	 * 仅本地显式打开：内部口在密钥为空时放行。默认 false，空密钥拒绝请求。
	 * 生产由启动校验禁止此项。
	 */
	private boolean allowInsecureInternalApi = false;
	/** 非生产：为平台管理员写入初始密码，便于本地 PoC。生产必须为空。 */
	private String devAdminPassword = "";
	private Verification verification = new Verification();
	private CookieSettings cookie = new CookieSettings();
	private LoginGuardSettings loginGuard = new LoginGuardSettings();
	private McpGatewayClient mcpGateway = new McpGatewayClient();
	/** 阶段 B：三个预置 client（portal-web / ai-gateway=aud=ai 换票 / mcp-gateway）。 */
	private OAuthClients oauth = new OAuthClients();
	/** 非真人系统管理员账号（user_type = SYSTEM，持有 platform.admin），见 SystemAdminBootstrap。 */
	private SystemAdmin systemAdmin = new SystemAdmin();
	/**
	 * 应用首次开通时默认授予的应用角色：app code → 逗号分隔的角色 code（如 {@code demo: member}，
	 * 环境变量 {@code IAM_APP_DEFAULT_ROLES_DEMO}）。只在用户第一次被开通该应用时授予（管理台开通、委托加人、纷享首登），
	 * 之后登录不会补加。未配置时保持原行为（管理台只给 user，委托加人给 member，纷享首登不给应用角色）。
	 * 入场券角色 user 总是保留。
	 */
	private Map<String, String> appDefaultRoles = new LinkedHashMap<>();
	/**
	 * 测试用：管理台「用户与访问」的「删除」按钮（物理删除用户及其 IAM 记录，审计保留）。
	 * 环境变量 {@code IAM_USER_HARD_DELETE_ENABLED}，默认 false；UAT 打开，生产保持关闭。
	 * 关闭时 {@code DELETE /api/v1/users/{id}} 返回 404，前端不显示按钮。只有平台超管能用。
	 */
	private boolean userHardDeleteEnabled = false;
	/** 管理端可以绑定的外部系统 code，逗号分隔。示例 {@code app-a}。 */
	private String externalIdSystems = "app-a";
	/** 内部接口允许业务系统自助写回的系统 code，逗号分隔。必须是 {@link #externalIdSystems} 的子集。 */
	private String externalIdInternalWritableSystems = "app-a";

	public static final String DEFAULT_JWT_SECRET = "iam-dev-jwt-secret-change-me-32bytes!!";

	public List<String> resolvePlatformAdminEmails() {
		Set<String> emails = new LinkedHashSet<>();
		for (String raw : platformAdminEmails) {
			if (!StringUtils.hasText(raw)) {
				continue;
			}
			Arrays.stream(raw.split("[,;\\s]+"))
					.map(EmailNormalizer::normalize)
					.filter(StringUtils::hasText)
					.forEach(emails::add);
		}
		return List.copyOf(emails);
	}

	/** 某应用配置的默认角色 code（去重、保持顺序）；未配置返回空列表。 */
	public List<String> resolveAppDefaultRoles(String appCode) {
		if (!StringUtils.hasText(appCode) || appDefaultRoles == null) {
			return List.of();
		}
		String key = appCode.trim().toLowerCase(Locale.ROOT);
		String raw = null;
		for (Map.Entry<String, String> entry : appDefaultRoles.entrySet()) {
			if (entry.getKey() != null && key.equals(entry.getKey().trim().toLowerCase(Locale.ROOT))) {
				raw = entry.getValue();
				break;
			}
		}
		if (!StringUtils.hasText(raw)) {
			return List.of();
		}
		Set<String> codes = new LinkedHashSet<>();
		Arrays.stream(raw.split("[,;\\s]+"))
				.map(String::trim)
				.filter(StringUtils::hasText)
				.forEach(codes::add);
		return List.copyOf(codes);
	}

	public Set<String> resolveExternalIdSystems() {
		return splitCodeSet(externalIdSystems);
	}

	public Set<String> resolveExternalIdInternalWritableSystems() {
		return splitCodeSet(externalIdInternalWritableSystems);
	}

	private static Set<String> splitCodeSet(String raw) {
		if (!StringUtils.hasText(raw)) {
			return Set.of();
		}
		Set<String> codes = new LinkedHashSet<>();
		Arrays.stream(raw.split("[,;\\s]+"))
				.map(String::trim)
				.filter(StringUtils::hasText)
				.map(value -> value.toLowerCase(Locale.ROOT))
				.forEach(codes::add);
		return Set.copyOf(codes);
	}

	public List<String> resolveAllowedAudiences() {
		Set<String> values = new LinkedHashSet<>();
		values.add(defaultAudience);
		for (String raw : allowedAudiences) {
			if (!StringUtils.hasText(raw)) {
				continue;
			}
			Arrays.stream(raw.split("[,;\\s]+"))
					.map(String::trim)
					.filter(StringUtils::hasText)
					.forEach(values::add);
		}
		return List.copyOf(values);
	}

	/** 配置了 RSA 私钥则发 RS256，否则 HS256（仅本地）。 */
	public boolean useRsa() {
		return StringUtils.hasText(jwtPrivateKeyPem);
	}

	public boolean hasScopedInternalKeys() {
		return internalScopedKeys != null && internalScopedKeys.hasAnyKey();
	}

	@Data
	public static class InternalScopedKeys {
		private String gateway = "";
		private String mcp = "";
		private String bizRead = "";
		private String bizWrite = "";

		public boolean hasAnyKey() {
			return StringUtils.hasText(gateway)
					|| StringUtils.hasText(mcp)
					|| StringUtils.hasText(bizRead)
					|| StringUtils.hasText(bizWrite);
		}
	}

	@Data
	public static class CookieSettings {
		/** 下发 HttpOnly refresh_token Cookie，消除前端 localStorage 持久化 14 天令牌风险。 */
		private boolean enabled = true;
		private String name = "iam_refresh_token";
		private String path = "/";
		private String sameSite = "Lax";
		/** 生产 HTTPS 建议 true；为 false 时若请求头 X-Forwarded-Proto=https 或 request.isSecure() 仍自动加 Secure。 */
		private boolean secure = false;
		/** 严格模式可设为 true，禁止 JSON body 返回 refreshToken；默认 false 保持平滑兼容。 */
		private boolean omitRefreshTokenInBody = false;
		/** 可选：跨子域/跨源使用 Cookie 刷新时允许的额外 Origin 列表（例如 https://console.example.com）。 */
		private List<String> allowedOrigins = List.of();
	}

	@Data
	public static class LoginGuardSettings {
		private int maxFailedAttempts = 5;
		private int windowMinutes = 15;
		private int lockMinutes = 15;
		private int maxIpFailedAttempts = 50;
		private int accountStatusMaxPerMinute = 20;
		/** 可信代理 CIDR（仅当 remoteAddr 落在此列表时从右向左解析 X-Forwarded-For，防客户端伪造绕过）。 */
		private String trustedProxies = "127.0.0.0/8,::1/128,172.16.0.0/12";
	}

	@Data
	public static class McpGatewayClient {
		private String baseUrl = "";
		private String internalApiKey = "";
		private int timeoutMs = 5000;
	}

	@Data
	public static class Verification {
		private int codeTtlMinutes = 10;
		private int resendIntervalSeconds = 60;
		private String mailSubject = "[IAM] Email verification code";
	}

	@Data
	public static class OAuthClients {
		private String portalClientId = "portal-web";
		private List<String> portalRedirectUris = new ArrayList<>(List.of("http://localhost:8011/oauth/callback"));
		private String aiGatewayClientId = "ai-gateway";
		private String aiGatewayClientSecret = "";
		private String mcpGatewayClientId = "mcp-gateway";
		private String mcpGatewayClientSecret = "";
		/** portal-web 建在此租户；空则回退纷享默认租户或 platform。 */
		private String defaultTenantCode = "";
		/** RFC 8693 换票生成 ai/mcp 短票时默认不再签发 14 天长效 refresh_token。 */
		private boolean issueRefreshOnGatewayExchange = false;
	}

	/**
	 * 系统管理员账号配置。password 只在账号第一次创建时使用（BCrypt 后写入 credentials），之后重启不再覆盖，
	 * 可在管理台修改。toString 不输出密码。
	 */
	@lombok.Getter
	@lombok.Setter
	public static class SystemAdmin {
		public static final String DEFAULT_USERNAME = "iam-admin";
		public static final String DEFAULT_DISPLAY_NAME = "系统管理员";
		/** 默认登录标识，不是可收信邮箱。 */
		public static final String DEFAULT_EMAIL = "admin@example.com";

		private String username = DEFAULT_USERNAME;
		private String displayName = DEFAULT_DISPLAY_NAME;
		/** 登录标识，不是可收信邮箱；系统账号不会收到激活/找回密码邮件。可配空，此时账号不带邮箱。 */
		private String email = DEFAULT_EMAIL;
		/** 只在首次创建时使用；为空且账号不存在时不创建（只打 WARN）。 */
		private String password = "";

		public String resolveUsername() {
			return StringUtils.hasText(username) ? username.trim() : DEFAULT_USERNAME;
		}

		public String resolveDisplayName() {
			return StringUtils.hasText(displayName) ? displayName.trim() : DEFAULT_DISPLAY_NAME;
		}

		/** 规范化后的邮箱；未配置返回 null。 */
		public String resolveEmail() {
			return EmailNormalizer.normalize(email);
		}

		public boolean hasPassword() {
			return StringUtils.hasText(password);
		}

		@Override
		public String toString() {
			return "SystemAdmin(username=" + resolveUsername() + ", displayName=" + resolveDisplayName()
					+ ", email=" + resolveEmail() + ", password=" + (hasPassword() ? "******" : "<unset>") + ")";
		}
	}
}
