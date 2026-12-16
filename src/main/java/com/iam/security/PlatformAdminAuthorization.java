package com.iam.security;

import com.iam.common.BusinessException;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.UUID;

/**
 * 平台管理员只认 platform 租户上的真实角色绑定，不信任 JWT 里的角色字符串。
 * tenant.admin 仍按目标租户查库；platform.admin / tenant.admin 为保留码。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PlatformAdminAuthorization {

	public static final String ROLE_PLATFORM_ADMIN = "platform.admin";
	public static final String ROLE_TENANT_ADMIN = "tenant.admin";
	public static final String PLATFORM_TENANT_CODE = "platform";

	private final RoleMapper roleMapper;
	private final TenantMapper tenantMapper;
	private final TenantMembershipMapper tenantMembershipMapper;

	public static boolean isPlatformAdminCode(String code) {
		return matchesReserved(code, ROLE_PLATFORM_ADMIN);
	}

	public static boolean isTenantAdminCode(String code) {
		return matchesReserved(code, ROLE_TENANT_ADMIN);
	}

	public static boolean isReservedRoleCode(String code) {
		return isPlatformAdminCode(code) || isTenantAdminCode(code);
	}

	public boolean isPlatformAdmin() {
		return isUserPlatformAdmin(AuthContext.getUserId());
	}

	/**
	 * 指定用户（不一定是当前操作人）此刻是否为有效平台超管：platform 租户 ACTIVE、其成员身份 ACTIVE、
	 * 持有 app_id 为空的 platform.admin。不看用户自身的 ACTIVE 状态（停用的超管仍算「持有超管」，改他也需要超管）。
	 */
	public boolean isUserPlatformAdmin(UUID userId) {
		if (userId == null) {
			return false;
		}
		Tenant platform = tenantMapper.findByCode(PLATFORM_TENANT_CODE);
		if (platform == null || !"ACTIVE".equals(platform.getStatus())) {
			return false;
		}
		TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(platform.getId(), userId);
		if (membership == null || !"ACTIVE".equals(membership.getStatus())) {
			return false;
		}
		return roleMapper.findByTenantIdAndUserId(platform.getId(), userId).stream()
				.anyMatch(role -> isPlatformAdminCode(role.getCode()) && role.getAppId() == null);
	}

	public void requirePlatformAdmin() {
		if (!isPlatformAdmin()) {
			throw BusinessException.forbidden("Platform admin required");
		}
	}

	/**
	 * 保留角色只能由平台管理员维护；platform.admin 仅能出现在 platform 租户且不能挂 app。
	 */
	public void assertCanManageReservedRole(UUID tenantId, String code, UUID appId) {
		if (!isReservedRoleCode(code)) {
			return;
		}
		requirePlatformAdmin();
		if (appId != null) {
			throw BusinessException.badRequest("Reserved role codes cannot be app-scoped");
		}
		if (isPlatformAdminCode(code)) {
			Tenant platform = tenantMapper.findByCode(PLATFORM_TENANT_CODE);
			if (platform == null || !platform.getId().equals(tenantId)) {
				throw BusinessException.badRequest("platform.admin is limited to the platform tenant");
			}
		}
	}

	/** platform.admin 只能赋给 platform 租户成员；tenant.admin 仍由本租户管理员分配。 */
	public void assertCanAssignReservedRole(UUID tenantId, Role role) {
		if (role == null || !isPlatformAdminCode(role.getCode())) {
			return;
		}
		requirePlatformAdmin();
		Tenant platform = tenantMapper.findByCode(PLATFORM_TENANT_CODE);
		if (platform == null
				|| !platform.getId().equals(tenantId)
				|| !platform.getId().equals(role.getTenantId())
				|| role.getAppId() != null) {
			throw BusinessException.forbidden("platform.admin can only be assigned in the platform tenant");
		}
	}

	public boolean hasTenantAccess(UUID tenantId) {
		if (tenantId == null) {
			return false;
		}
		if (isPlatformAdmin()) {
			return true;
		}
		UUID userId = AuthContext.getUserId();
		if (userId == null) {
			return false;
		}
		if (!isActiveTenantMember(tenantId, userId)) {
			return false;
		}
		List<Role> roles = roleMapper.findByTenantIdAndUserId(tenantId, userId);
		return roles.stream().anyMatch(r -> isTenantAdminCode(r.getCode()) && r.getAppId() == null);
	}

	private boolean isActiveTenantMember(UUID tenantId, UUID userId) {
		Tenant tenant = tenantMapper.findById(tenantId);
		if (tenant == null || !"ACTIVE".equals(tenant.getStatus())) {
			return false;
		}
		TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId);
		return membership != null && "ACTIVE".equals(membership.getStatus());
	}

	public void requireTenantAccess(UUID tenantId) {
		if (tenantId == null) {
			throw BusinessException.badRequest("tenantId is required");
		}
		if (!hasTenantAccess(tenantId)) {
			if (AuthContext.getUserId() == null) {
				throw BusinessException.unauthorized("Not authenticated or token expired");
			}
			throw BusinessException.forbidden("Access to this tenant is denied");
		}
	}

	/**
	 * 当前用户能否使用 IAM 管理台：平台超管，或在任一租户持有 tenant.admin（app_id 为空）。
	 * 与 {@link #hasTenantAccess(UUID)} 一样只看角色绑定；具体能管哪个租户仍由各接口按目标租户校验。
	 */
	public boolean hasConsoleAccess() {
		return isUserConsoleAdmin(AuthContext.getUserId());
	}

	/** 指定用户能否使用 IAM 管理台（见 {@link #hasConsoleAccess()}）。校验所在租户与成员身份必须为 ACTIVE。 */
	public boolean isUserConsoleAdmin(UUID userId) {
		if (userId == null) {
			return false;
		}
		if (isUserPlatformAdmin(userId)) {
			return true;
		}
		List<Role> roles = roleMapper.findByUserId(userId);
		return roles != null && roles.stream()
				.filter(r -> r != null && r.getAppId() == null && isTenantAdminCode(r.getCode()))
				.anyMatch(r -> isActiveTenantMember(r.getTenantId(), userId));
	}

	/** 管理台接口统一入口：未登录 401，非管理员 403。 */
	public void requireConsoleAdmin() {
		UUID userId = AuthContext.getUserId();
		if (userId == null) {
			throw BusinessException.unauthorized("Not authenticated or token expired");
		}
		if (!isUserConsoleAdmin(userId)) {
			log.warn("console access denied: op=console.access operator={} tenantId={} reason=neither platform.admin nor tenant.admin",
					userId, AuthContext.getTenantId());
			throw BusinessException.forbidden("IAM console requires platform admin or tenant admin");
		}
	}

	private static boolean matchesReserved(String code, String reserved) {
		return StringUtils.hasText(code) && reserved.equalsIgnoreCase(code.trim());
	}
}
