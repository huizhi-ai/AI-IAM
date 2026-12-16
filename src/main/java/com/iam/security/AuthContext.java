package com.iam.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class AuthContext {

	public static final String USER_ID_ATTRIBUTE = "auth.userId";
	public static final String ROLES_ATTRIBUTE = "auth.roles";
	public static final String PERMISSIONS_ATTRIBUTE = "auth.permissions";
	public static final String TENANT_ID_ATTRIBUTE = "auth.tenantId";
	public static final String APP_ATTRIBUTE = "auth.app";
	public static final String DATA_SCOPE_ATTRIBUTE = "auth.dataScope";
	public static final String AUTH_METHOD_ATTRIBUTE = "auth.method";
	/** @deprecated use {@link #APP_ATTRIBUTE} */
	@Deprecated
	public static final String PRODUCT_ATTRIBUTE = APP_ATTRIBUTE;

	private AuthContext() {
	}

	public static void setUserId(HttpServletRequest request, UUID userId) {
		request.setAttribute(USER_ID_ATTRIBUTE, userId);
	}

	public static void setRoles(HttpServletRequest request, List<String> roles) {
		request.setAttribute(ROLES_ATTRIBUTE, roles);
	}

	public static void setTenantId(HttpServletRequest request, UUID tenantId) {
		request.setAttribute(TENANT_ID_ATTRIBUTE, tenantId);
	}

	public static void setPermissions(HttpServletRequest request, List<String> permissions) {
		request.setAttribute(PERMISSIONS_ATTRIBUTE, permissions);
	}

	public static void setApp(HttpServletRequest request, String app) {
		request.setAttribute(APP_ATTRIBUTE, app);
	}

	public static void setDataScope(HttpServletRequest request, String dataScope) {
		request.setAttribute(DATA_SCOPE_ATTRIBUTE, dataScope);
	}

	public static void setAuthenticationMethod(HttpServletRequest request, String authMethod) {
		request.setAttribute(AUTH_METHOD_ATTRIBUTE, authMethod);
	}

	/** @deprecated use {@link #setApp(HttpServletRequest, String)} */
	@Deprecated
	public static void setProduct(HttpServletRequest request, String product) {
		setApp(request, product);
	}

	public static UUID getUserId() {
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
			return null;
		}
		Object value = servletAttributes.getRequest().getAttribute(USER_ID_ATTRIBUTE);
		if (value instanceof UUID userId) {
			return userId;
		}
		return null;
	}

	@SuppressWarnings("unchecked")
	public static List<String> getRoles() {
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
			return Collections.emptyList();
		}
		Object value = servletAttributes.getRequest().getAttribute(ROLES_ATTRIBUTE);
		if (value instanceof List<?> roles) {
			return (List<String>) roles;
		}
		return Collections.emptyList();
	}

	public static UUID getTenantId() {
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
			return null;
		}
		Object value = servletAttributes.getRequest().getAttribute(TENANT_ID_ATTRIBUTE);
		if (value instanceof UUID tenantId) {
			return tenantId;
		}
		return null;
	}

	@SuppressWarnings("unchecked")
	public static List<String> getPermissions() {
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
			return Collections.emptyList();
		}
		Object value = servletAttributes.getRequest().getAttribute(PERMISSIONS_ATTRIBUTE);
		if (value instanceof List<?> permissions) {
			return (List<String>) permissions;
		}
		return Collections.emptyList();
	}

	public static String getApp() {
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
			return null;
		}
		Object value = servletAttributes.getRequest().getAttribute(APP_ATTRIBUTE);
		if (value instanceof String app) {
			return app;
		}
		return null;
	}

	public static String getDataScope() {
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
			return null;
		}
		Object value = servletAttributes.getRequest().getAttribute(DATA_SCOPE_ATTRIBUTE);
		if (value instanceof String dataScope) {
			return dataScope;
		}
		return null;
	}

	public static String getAuthenticationMethod() {
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
			return null;
		}
		Object value = servletAttributes.getRequest().getAttribute(AUTH_METHOD_ATTRIBUTE);
		return value instanceof String authMethod ? authMethod : null;
	}

	/** @deprecated use {@link #getApp()} */
	@Deprecated
	public static String getProduct() {
		return getApp();
	}
}
