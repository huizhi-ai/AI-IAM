package com.iam.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iam.client.DingTalkClient;
import com.iam.client.dingtalk.DingTalkUserProfile;
import com.iam.common.BusinessException;
import com.iam.common.EmailNormalizer;
import com.iam.common.ErrorCodes;
import com.iam.common.LogMask;
import com.iam.config.DingTalkProperties;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.User;
import com.iam.domain.UserTypes;
import com.iam.dto.DingTalkAuthorizeUrlResponse;
import com.iam.dto.DingTalkSsoLoginRequest;
import com.iam.dto.LoginResponse;
import com.iam.dto.TokenExchangeRequest;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.UserMapper;
import com.iam.security.AuthContext;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class DingTalkSsoService {

	private static final SecureRandom STATE_RANDOM = new SecureRandom();

	private final DingTalkProperties properties;
	private final DingTalkClient dingTalkClient;
	private final FederatedIdentityMapper federatedIdentityMapper;
	private final UserMapper userMapper;
	private final AuthService authService;
	private final SsoStateService ssoStateService;
	private final AuditService auditService;
	private final ObjectMapper objectMapper;

	public DingTalkAuthorizeUrlResponse createAuthorizeUrl() {
		if (!properties.isSsoConfigured()) {
			throw BusinessException.forbidden("钉钉扫码登录未启用或未配置");
		}
		String redirectUrl = resolveRedirectUrl();
		String state = createState();
		String authorizeUrl = UriComponentsBuilder
				.fromUriString(properties.normalizedAuthorizeBaseUrl() + DingTalkClient.AUTHORIZE_PATH)
				.queryParam("redirect_uri", redirectUrl)
				.queryParam("response_type", "code")
				.queryParam("client_id", properties.getClientId())
				.queryParam("scope", "openid")
				.queryParam("prompt", "consent")
				.queryParam("state", state)
				.build()
				.encode()
				.toUriString();
		ssoStateService.save(state, DingTalkClient.PROVIDER);
		return new DingTalkAuthorizeUrlResponse(authorizeUrl, state);
	}

	/**
	 * DingTalk browser redirect. Exchanges authCode, issues a JWT for the default app,
	 * then returns a frontend URL with the token in the hash fragment.
	 */
	public String completeBrowserLogin(String authCode, String code, String state, String error,
			HttpServletRequest request) {
		if (StringUtils.hasText(error)) {
			return errorRedirect("已取消钉钉登录");
		}
		String resolvedCode = StringUtils.hasText(authCode) ? authCode : code;
		if (!StringUtils.hasText(resolvedCode) || !StringUtils.hasText(state)) {
			return errorRedirect("钉钉登录请求无效或已过期，请重新扫码");
		}
		try {
			DingTalkSsoLoginRequest loginRequest = new DingTalkSsoLoginRequest();
			loginRequest.setAuthCode(resolvedCode);
			loginRequest.setState(state);
			loginRequest.setApp(defaultApp());
			LoginResponse issued = loginByCode(loginRequest);
			LoginResponse exchanged = exchangeForDefaultApp(issued, request);
			return successRedirect(exchanged);
		}
		catch (BusinessException ex) {
			log.warn("DingTalk callback rejected: code={}, message={}", ex.getCode(), ex.getMessage());
			return errorRedirect(ex.getMessage());
		}
		catch (RuntimeException ex) {
			log.error("DingTalk browser callback failed", ex);
			return errorRedirect("钉钉登录暂时不可用");
		}
	}

	public LoginResponse loginByCode(DingTalkSsoLoginRequest request) {
		if (!properties.isSsoConfigured()) {
			throw BusinessException.forbidden("钉钉扫码登录未启用或未配置");
		}
		if (!StringUtils.hasText(request.getApp())) {
			request.setApp(defaultApp());
		}
		ssoStateService.consume(request.getState(), DingTalkClient.PROVIDER);
		DingTalkUserProfile profile = dingTalkClient.resolveUserByCode(request.getAuthCode());
		FederatedIdentity identity = findIdentity(profile);
		if (identity == null) {
			// 除密码外不打码：方便管理员据 unionId/email/mobile 在管理台完成绑定
			log.warn("DingTalk SSO rejected: identity not pre-bound (unionId={}, openId={}, subject={}, email={}, mobile={}, nick={})",
					profile.unionId(), profile.openId(), profile.subject(), profile.email(), profile.mobile(), profile.nick());
			auditService.record(AuditService.SSO_FAILURE, request.getTenantId(), null, false, null);
			throw BusinessException.forbidden("钉钉账号未绑定，请联系管理员");
		}
		User user = userMapper.findById(identity.getUserId());
		if (user == null || !"ACTIVE".equals(user.getStatus())) {
			log.warn("DingTalk SSO rejected: user missing or disabled (subject={}, userId={}, email={})",
					profile.subject(), identity.getUserId(), profile.email());
			auditService.record(AuditService.SSO_FAILURE, request.getTenantId(), identity.getUserId(), false, null);
			throw BusinessException.forbidden("账号已停用，请联系管理员");
		}
		if (UserTypes.isSystem(user)) {
			log.warn("DingTalk SSO rejected: identity is bound to a system account, which can only sign in with "
					+ "username and password (subject={}, userId={}, username={}, email={}, requestedTenantId={}, app={})",
					profile.subject(), user.getId(), user.getUsername(), profile.email(), request.getTenantId(),
					request.getApp());
			auditService.record(AuditService.SSO_FAILURE, request.getTenantId(), user.getId(), false, null);
			throw BusinessException.forbidden("系统账号只能用用户名和密码登录");
		}
		updateProfileSnapshot(identity, profile);
		LoginResponse response = authService.issueLoginForUser(
				user, request.getTenantId(), request.getApp(), AuthService.AUTH_METHOD_DINGTALK);
		UUID tenantId = response.getUser() != null ? response.getUser().getTenantId() : request.getTenantId();
		log.info("DingTalk SSO success (subject={}, email={}, mobile={}, userId={}, tenantId={}, app={})",
				LogMask.maskOpaque(profile.subject()), LogMask.maskEmail(profile.email()),
				LogMask.maskPhone(profile.mobile()), user.getId(), tenantId, request.getApp());
		auditService.record(AuditService.SSO_SUCCESS, tenantId, user.getId(), true, null);
		return response;
	}

	private FederatedIdentity findIdentity(DingTalkUserProfile profile) {
		FederatedIdentity identity = null;
		if (StringUtils.hasText(profile.unionId())) {
			identity = federatedIdentityMapper.findByProviderAndSubject(
					DingTalkClient.PROVIDER, profile.unionId());
		}
		if (identity == null && StringUtils.hasText(profile.openId())
				&& !profile.openId().equals(profile.unionId())) {
			identity = federatedIdentityMapper.findByProviderAndSubject(
					DingTalkClient.PROVIDER, profile.openId());
		}
		return identity;
	}

	private void updateProfileSnapshot(FederatedIdentity identity, DingTalkUserProfile profile) {
		Map<String, String> snapshot = new LinkedHashMap<>();
		putIfPresent(snapshot, "unionId", profile.unionId());
		putIfPresent(snapshot, "openId", profile.openId());
		putIfPresent(snapshot, "nick", profile.nick());
		putIfPresent(snapshot, "email", profile.email());
		putIfPresent(snapshot, "mobile", profile.mobile());
		try {
			identity.setProfileSnapshot(objectMapper.writeValueAsString(snapshot));
			identity.setEmail(EmailNormalizer.normalize(profile.email()));
			federatedIdentityMapper.updateProfile(identity);
		}
		catch (JsonProcessingException ex) {
			log.warn("Unable to serialize DingTalk profile for identity {}", identity.getId(), ex);
		}
	}

	private String resolveRedirectUrl() {
		String base = normalizeBaseUrl(properties.getPublicBaseUrl());
		if (!StringUtils.hasText(base)) {
			throw new BusinessException(ErrorCodes.INTERNAL, "无法生成钉钉回调地址，请配置 IAM_DINGTALK_PUBLIC_BASE_URL");
		}
		String path = properties.getRedirectPath();
		if (!StringUtils.hasText(path)) {
			path = "/api/v1/auth/sso/dingtalk/callback";
		}
		return base + (path.startsWith("/") ? path : "/" + path);
	}

	public String errorRedirect(String message) {
		String target = firstNonBlank(properties.getErrorRedirectUrl(),
				joinBase(properties.getPublicBaseUrl(), "/login"));
		if (!StringUtils.hasText(target)) {
			target = "/login";
		}
		return UriComponentsBuilder.fromUriString(target)
				.replaceQueryParam("iam_error", StringUtils.hasText(message) ? message : "钉钉登录失败")
				.build()
				.encode()
				.toUriString();
	}

	private LoginResponse exchangeForDefaultApp(LoginResponse issued, HttpServletRequest request) {
		if (issued == null || issued.getUser() == null) {
			throw new BusinessException(ErrorCodes.INTERNAL, "钉钉登录失败");
		}
		if (request != null) {
			AuthContext.setUserId(request, issued.getUser().getId());
			AuthContext.setTenantId(request, issued.getUser().getTenantId());
			AuthContext.setApp(request, issued.getUser().getApp());
			AuthContext.setAuthenticationMethod(request, AuthService.AUTH_METHOD_DINGTALK);
		}
		TokenExchangeRequest exchange = new TokenExchangeRequest();
		exchange.setAudience(defaultApp());
		exchange.setApp(defaultApp());
		exchange.setTenantId(issued.getUser().getTenantId());
		return authService.exchange(issued.getUser().getId(), exchange);
	}

	private String successRedirect(LoginResponse login) {
		String target = firstNonBlank(properties.getSuccessRedirectUrl(),
				joinBase(properties.getPublicBaseUrl(), "/"));
		if (!StringUtils.hasText(target)) {
			target = "/";
		}
		String token = login.getAccessToken() == null ? "" : login.getAccessToken();
		String fragment = "access_token=" + UriUtils.encode(token, StandardCharsets.UTF_8);
		if (StringUtils.hasText(login.getRefreshToken())) {
			fragment += "&refresh_token=" + UriUtils.encode(login.getRefreshToken(), StandardCharsets.UTF_8);
		}
		return UriComponentsBuilder.fromUriString(target)
				.fragment(fragment)
				.build(true)
				.toUriString();
	}

	private String defaultApp() {
		return StringUtils.hasText(properties.getDefaultApp()) ? properties.getDefaultApp().trim() : "demo";
	}

	private static String firstNonBlank(String... values) {
		if (values == null) {
			return "";
		}
		for (String value : values) {
			if (StringUtils.hasText(value)) {
				return value.trim();
			}
		}
		return "";
	}

	private static String joinBase(String baseUrl, String path) {
		String base = normalizeBaseUrl(baseUrl);
		if (!StringUtils.hasText(base)) {
			return "";
		}
		return base + (path.startsWith("/") ? path : "/" + path);
	}

	private static String createState() {
		byte[] bytes = new byte[24];
		STATE_RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private static String normalizeBaseUrl(String baseUrl) {
		if (!StringUtils.hasText(baseUrl)) {
			return "";
		}
		String base = baseUrl.trim();
		while (base.endsWith("/")) {
			base = base.substring(0, base.length() - 1);
		}
		return base;
	}

	private static void putIfPresent(Map<String, String> target, String key, String value) {
		if (StringUtils.hasText(value)) {
			target.put(key, value);
		}
	}
}
