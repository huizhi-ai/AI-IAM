package com.iam.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iam.common.ApiResponse;
import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.IamProperties;
import com.iam.service.AuthService;
import com.iam.service.JwtService;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@Component
public class JwtAuthenticationInterceptor implements HandlerInterceptor {

	private final JwtService jwtService;
	private final ObjectMapper objectMapper;
	private final AuthService authService;
	private final IamProperties iamProperties;

	public JwtAuthenticationInterceptor(JwtService jwtService, ObjectMapper objectMapper,
			@Lazy AuthService authService, IamProperties iamProperties) {
		this.jwtService = jwtService;
		this.objectMapper = objectMapper;
		this.authService = authService;
		this.iamProperties = iamProperties;
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
			throws Exception {
		if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
			return true;
		}
		try {
			String authorization = request.getHeader("Authorization");
			if (!StringUtils.hasText(authorization) || !authorization.startsWith("Bearer ")) {
				throw BusinessException.unauthorized("Not authenticated or token expired");
			}
			String token = authorization.substring("Bearer ".length()).trim();
			Claims claims = jwtService.parseAndValidate(token);
			if (authService.isAccessRevoked(jwtService.resolveJti(claims))) {
				throw BusinessException.unauthorized("Token has been revoked");
			}
			UUID userId = jwtService.resolveUserId(claims);
			UUID tenantId = jwtService.resolveTenantId(claims);
			authService.assertLivePrincipal(userId, tenantId);
			String audience = jwtService.resolveAudience(claims);
			String portal = iamProperties.getDefaultAudience();
			if (!StringUtils.hasText(audience) || !portal.equals(audience)) {
				// 管理面只接受 portal 票；ai/mcp 短票不得回打 /api/v1。
				throw BusinessException.forbidden("management API requires " + portal + " audience");
			}
			List<String> roles = jwtService.resolveRoles(claims);
			List<String> permissions = jwtService.resolvePermissions(claims);
			String app = jwtService.resolveApp(claims);
			AuthContext.setUserId(request, userId);
			AuthContext.setRoles(request, roles);
			AuthContext.setPermissions(request, permissions);
			AuthContext.setTenantId(request, tenantId);
			AuthContext.setApp(request, app);
			AuthContext.setDataScope(request, jwtService.resolveDataScope(claims));
			List<String> authenticationMethods = jwtService.resolveAuthenticationMethods(claims);
			AuthContext.setAuthenticationMethod(request,
					authenticationMethods.isEmpty() ? null : authenticationMethods.get(0));
			return true;
		}
		catch (BusinessException ex) {
			if (ex.getCode() == ErrorCodes.FORBIDDEN) {
				writeJson(response, HttpServletResponse.SC_FORBIDDEN, ErrorCodes.FORBIDDEN, ex.getMessage());
				return false;
			}
			// 停用用户/租户统一 401，避免改成 403 让前端误判成权限问题。
			writeJson(response, HttpServletResponse.SC_UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, ex.getMessage());
			return false;
		}
	}

	private void writeJson(HttpServletResponse response, int status, int code, String message) throws Exception {
		response.setStatus(status);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		objectMapper.writeValue(response.getWriter(), ApiResponse.fail(code, message));
	}
}
