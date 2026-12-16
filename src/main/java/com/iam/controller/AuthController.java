package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.IamProperties;
import com.iam.dto.AccountLookupResponse;
import com.iam.dto.AppResponse;
import com.iam.dto.ConfirmPasswordRequest;
import com.iam.dto.DingTalkAuthorizeUrlResponse;
import com.iam.dto.DingTalkSsoLoginRequest;
import com.iam.dto.FxiaokeAuthorizeUrlResponse;
import com.iam.dto.FxiaokeSsoLoginRequest;
import com.iam.dto.LoginRequest;
import com.iam.dto.LoginResponse;
import com.iam.dto.MyAccessResponse;
import com.iam.dto.RefreshRequest;
import com.iam.dto.SendCodeRequest;
import com.iam.dto.TokenExchangeRequest;
import com.iam.dto.SendCodeResponse;
import com.iam.dto.SwitchContextRequest;
import com.iam.dto.UpdateMeRequest;
import com.iam.dto.ChangeMyPasswordRequest;
import com.iam.dto.UserResponse;
import com.iam.security.CurrentUserId;
import com.iam.service.AuthService;
import com.iam.service.DingTalkSsoService;
import com.iam.service.FxiaokeSsoService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

	private final AuthService authService;
	private final FxiaokeSsoService fxiaokeSsoService;
	private final DingTalkSsoService dingTalkSsoService;
	@Autowired(required = false)
	private IamProperties iamProperties;

	@PostMapping("/login")
	public ApiResponse<LoginResponse> login(@Valid @RequestBody LoginRequest request,
			HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
		LoginResponse response = authService.login(request);
		return ApiResponse.ok(attachRefreshCookie(httpRequest, httpResponse, response));
	}

	@PostMapping("/account-status")
	public ApiResponse<AccountLookupResponse> lookupAccountStatus(@Valid @RequestBody SendCodeRequest request) {
		return ApiResponse.ok(authService.lookupAccountStatus(request.getEmail()));
	}

	@PostMapping("/activation/send-code")
	public ApiResponse<SendCodeResponse> sendActivationCode(@Valid @RequestBody SendCodeRequest request) {
		return ApiResponse.ok(authService.sendActivationCode(request.getEmail()));
	}

	@PostMapping("/activation/confirm")
	public ApiResponse<Void> confirmActivation(@Valid @RequestBody ConfirmPasswordRequest request) {
		authService.confirmActivation(request);
		return ApiResponse.ok(null);
	}

	@PostMapping("/password-reset/send-code")
	public ApiResponse<SendCodeResponse> sendPasswordResetCode(@Valid @RequestBody SendCodeRequest request) {
		return ApiResponse.ok(authService.sendPasswordResetCode(request.getEmail()));
	}

	@PostMapping("/password-reset/confirm")
	public ApiResponse<Void> confirmPasswordReset(@Valid @RequestBody ConfirmPasswordRequest request) {
		authService.confirmPasswordReset(request);
		return ApiResponse.ok(null);
	}

	@GetMapping("/me")
	public ApiResponse<UserResponse> me(@CurrentUserId UUID userId) {
		return ApiResponse.ok(authService.me(userId));
	}

	@PutMapping("/me")
	public ApiResponse<UserResponse> updateMe(@CurrentUserId UUID userId,
			@RequestBody UpdateMeRequest request) {
		return ApiResponse.ok(authService.updateMe(userId, request));
	}

	@PostMapping("/me/password")
	public ApiResponse<Void> changeMyPassword(@CurrentUserId UUID userId,
			@Valid @RequestBody ChangeMyPasswordRequest request) {
		authService.changeMyPassword(userId, request);
		return ApiResponse.ok(null);
	}

	@GetMapping("/apps")
	public ApiResponse<List<AppResponse>> apps(@CurrentUserId UUID userId,
			@RequestParam(required = false) UUID tenantId) {
		return ApiResponse.ok(authService.listApps(userId, tenantId));
	}

	@GetMapping("/my-access")
	public ApiResponse<List<MyAccessResponse>> myAccess(@CurrentUserId UUID userId) {
		return ApiResponse.ok(authService.listMyAccess(userId));
	}

	@PostMapping("/switch-context")
	public ApiResponse<LoginResponse> switchContext(@CurrentUserId UUID userId,
			@Valid @RequestBody SwitchContextRequest request,
			HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
		return ApiResponse.ok(attachRefreshCookie(httpRequest, httpResponse, authService.switchContext(userId, request)));
	}

	@PostMapping("/refresh")
	public ApiResponse<LoginResponse> refresh(@RequestBody(required = false) RefreshRequest request,
			HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
		boolean usedBody = request != null && StringUtils.hasText(request.getRefreshToken());
		if (!usedBody) {
			assertCookieRefreshOriginSafe(httpRequest);
		}
		String rawRefresh = resolveRefreshToken(httpRequest, request);
		RefreshRequest resolved = new RefreshRequest();
		resolved.setRefreshToken(rawRefresh);
		try {
			LoginResponse response = authService.refresh(resolved);
			return ApiResponse.ok(attachRefreshCookie(httpRequest, httpResponse, response));
		}
		catch (BusinessException ex) {
			if (ex.getCode() != ErrorCodes.FORBIDDEN && ex.getCode() != ErrorCodes.REFRESH_ROTATED_GRACE) {
				clearRefreshCookie(httpRequest, httpResponse);
			}
			throw ex;
		}
	}

	@PostMapping("/logout")
	public ApiResponse<Void> logout(@CurrentUserId UUID userId, HttpServletRequest httpRequest,
			HttpServletResponse httpResponse) {
		authService.logout(userId, httpRequest.getHeader("Authorization"));
		clearRefreshCookie(httpRequest, httpResponse);
		return ApiResponse.ok(null);
	}

	@PostMapping("/token/exchange")
	public ApiResponse<LoginResponse> exchange(@CurrentUserId UUID userId,
			@Valid @RequestBody TokenExchangeRequest request) {
		return ApiResponse.ok(authService.exchange(userId, request));
	}

	@PostMapping("/sso/fxiaoke")
	public ApiResponse<LoginResponse> ssoFxiaoke(@Valid @RequestBody FxiaokeSsoLoginRequest request,
			HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
		return ApiResponse.ok(attachRefreshCookie(httpRequest, httpResponse,
				fxiaokeSsoService.loginByFxiaokeCode(request)));
	}

	@GetMapping("/sso/fxiaoke/authorize-url")
	public ApiResponse<FxiaokeAuthorizeUrlResponse> fxiaokeAuthorizeUrl() {
		String requestBaseUrl = ServletUriComponentsBuilder.fromCurrentContextPath()
				.build()
				.toUriString();
		return ApiResponse.ok(fxiaokeSsoService.createAuthorizeUrl(requestBaseUrl));
	}

	@PostMapping("/sso/dingtalk")
	public ApiResponse<LoginResponse> ssoDingTalk(@Valid @RequestBody DingTalkSsoLoginRequest request,
			HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
		return ApiResponse.ok(attachRefreshCookie(httpRequest, httpResponse,
				dingTalkSsoService.loginByCode(request)));
	}

	@GetMapping("/sso/dingtalk/authorize-url")
	public ApiResponse<DingTalkAuthorizeUrlResponse> dingTalkAuthorizeUrl() {
		return ApiResponse.ok(dingTalkSsoService.createAuthorizeUrl());
	}

	@GetMapping("/sso/dingtalk/callback")
	public ResponseEntity<Void> dingTalkCallback(
			@RequestParam(required = false) String authCode,
			@RequestParam(required = false) String code,
			@RequestParam(required = false) String state,
			@RequestParam(required = false) String error,
			HttpServletRequest httpRequest) {
		String location = dingTalkSsoService.completeBrowserLogin(authCode, code, state, error, httpRequest);
		return ResponseEntity.status(HttpStatus.FOUND)
				.header(HttpHeaders.LOCATION, location)
				.build();
	}

	private LoginResponse attachRefreshCookie(HttpServletRequest httpRequest, HttpServletResponse httpResponse,
			LoginResponse response) {
		if (response == null || !StringUtils.hasText(response.getRefreshToken()) || httpResponse == null) {
			return response;
		}
		IamProperties.CookieSettings cookie = cookieSettings();
		if (!cookie.isEnabled()) {
			return response;
		}
		int maxAgeDays = iamProperties != null ? Math.max(1, iamProperties.getRefreshTokenExpireDays()) : 14;
		ResponseCookie built = ResponseCookie.from(cookie.getName(), response.getRefreshToken())
				.httpOnly(true)
				.secure(isSecureRequest(httpRequest, cookie))
				.path(StringUtils.hasText(cookie.getPath()) ? cookie.getPath() : "/")
				.sameSite(StringUtils.hasText(cookie.getSameSite()) ? cookie.getSameSite() : "Lax")
				.maxAge(Duration.ofDays(maxAgeDays))
				.build();
		httpResponse.addHeader(HttpHeaders.SET_COOKIE, built.toString());
		response.setRefreshCookieIssued(true);
		if (cookie.isOmitRefreshTokenInBody()) {
			response.setRefreshToken(null);
		}
		return response;
	}

	private void clearRefreshCookie(HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
		if (httpResponse == null) {
			return;
		}
		IamProperties.CookieSettings cookie = cookieSettings();
		ResponseCookie cleared = ResponseCookie.from(cookie.getName(), "")
				.httpOnly(true)
				.secure(isSecureRequest(httpRequest, cookie))
				.path(StringUtils.hasText(cookie.getPath()) ? cookie.getPath() : "/")
				.sameSite(StringUtils.hasText(cookie.getSameSite()) ? cookie.getSameSite() : "Lax")
				.maxAge(0)
				.build();
		httpResponse.addHeader(HttpHeaders.SET_COOKIE, cleared.toString());
	}

	private String resolveRefreshToken(HttpServletRequest httpRequest, RefreshRequest body) {
		if (body != null && StringUtils.hasText(body.getRefreshToken())) {
			return body.getRefreshToken().trim();
		}
		if (httpRequest != null && httpRequest.getCookies() != null) {
			String cookieName = cookieSettings().getName();
			for (Cookie c : httpRequest.getCookies()) {
				if (cookieName.equals(c.getName()) && StringUtils.hasText(c.getValue())) {
					return c.getValue().trim();
				}
			}
		}
		throw BusinessException.unauthorized("Refresh token is required");
	}

	private IamProperties.CookieSettings cookieSettings() {
		return iamProperties != null && iamProperties.getCookie() != null
				? iamProperties.getCookie()
				: new IamProperties.CookieSettings();
	}

	private static boolean isSecureRequest(HttpServletRequest request, IamProperties.CookieSettings cookie) {
		if (cookie.isSecure()) {
			return true;
		}
		if (request == null) {
			return false;
		}
		return request.isSecure() || "https".equalsIgnoreCase(request.getHeader("X-Forwarded-Proto"));
	}

	/** Cookie 自动续期必须防范跨站/跨子域 CSRF：校验 Origin（若携带）必须属于本站、Issuer 或显式白名单。 */
	private void assertCookieRefreshOriginSafe(HttpServletRequest request) {
		if (request == null) {
			return;
		}
		String sourceOrigin = request.getHeader(HttpHeaders.ORIGIN);
		if (!StringUtils.hasText(sourceOrigin)) {
			String referer = request.getHeader(HttpHeaders.REFERER);
			if (StringUtils.hasText(referer)) {
				sourceOrigin = extractOrigin(referer);
			}
		}
		if (!StringUtils.hasText(sourceOrigin) || "null".equalsIgnoreCase(sourceOrigin.trim())) {
			return;
		}
		URI originUri = safeUri(sourceOrigin.trim());
		if (originUri == null || !StringUtils.hasText(originUri.getHost())) {
			throw BusinessException.forbidden("Invalid request origin");
		}
		if (isAllowedOrigin(originUri, request)) {
			return;
		}
		throw BusinessException.forbidden("Cross-origin cookie refresh rejected");
	}

	private boolean isAllowedOrigin(URI originUri, HttpServletRequest request) {
		String originHost = originUri.getHost().toLowerCase();
		int originPort = effectivePort(originUri);
		IamProperties.CookieSettings cookie = cookieSettings();
		if (cookie.getAllowedOrigins() != null) {
			for (String allowed : cookie.getAllowedOrigins()) {
				URI allowedUri = safeUri(allowed);
				if (allowedUri != null && originHost.equalsIgnoreCase(allowedUri.getHost())
						&& originPort == effectivePort(allowedUri)) {
					return true;
				}
			}
		}
		if (iamProperties != null && StringUtils.hasText(iamProperties.getIssuer())) {
			URI issuerUri = safeUri(iamProperties.getIssuer());
			if (issuerUri != null && originHost.equalsIgnoreCase(issuerUri.getHost())
					&& originPort == effectivePort(issuerUri)) {
				return true;
			}
		}
		String forwardedHost = request.getHeader("X-Forwarded-Host");
		String hostHeader = StringUtils.hasText(forwardedHost)
				? forwardedHost.split(",")[0].trim()
				: request.getHeader(HttpHeaders.HOST);
		if (StringUtils.hasText(hostHeader)) {
			String reqHost = hostHeader.contains(":") ? hostHeader.substring(0, hostHeader.indexOf(':')) : hostHeader;
			if (originHost.equalsIgnoreCase(reqHost)) {
				if (isLoopback(originHost)) {
					return true;
				}
				int reqPort = requestPort(hostHeader, isSecureRequest(request, cookie));
				if (originPort == reqPort) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean isLoopback(String host) {
		return "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "::1".equals(host);
	}

	private static String extractOrigin(String url) {
		URI uri = safeUri(url);
		if (uri == null || !StringUtils.hasText(uri.getScheme()) || !StringUtils.hasText(uri.getHost())) {
			return null;
		}
		return uri.getPort() > 0
				? uri.getScheme() + "://" + uri.getHost() + ":" + uri.getPort()
				: uri.getScheme() + "://" + uri.getHost();
	}

	private static URI safeUri(String raw) {
		if (!StringUtils.hasText(raw)) {
			return null;
		}
		try {
			return URI.create(raw.trim());
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

	private static int effectivePort(URI uri) {
		if (uri.getPort() > 0) {
			return uri.getPort();
		}
		return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
	}

	private static int requestPort(String hostHeader, boolean secure) {
		int idx = hostHeader.indexOf(':');
		if (idx > 0 && idx + 1 < hostHeader.length()) {
			try {
				return Integer.parseInt(hostHeader.substring(idx + 1));
			}
			catch (NumberFormatException ignored) {
				// fallback
			}
		}
		return secure ? 443 : 80;
	}
}
