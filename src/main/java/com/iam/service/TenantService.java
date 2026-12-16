package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.dto.TenantCreateRequest;
import com.iam.dto.TenantResponse;
import com.iam.dto.TenantUpdateRequest;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMapper;
import com.iam.security.AuthContext;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.PrincipalLiveCache;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TenantService {

	private final TenantMapper tenantMapper;
	private final RoleMapper roleMapper;
	private final PlatformAdminAuthorization authorization;
	private final PrincipalLiveCache principalLiveCache;
	private final AdminAuditService adminAuditService;

	public List<TenantResponse> list() {
		authorization.requirePlatformAdmin();
		return tenantMapper.findAll().stream().map(this::toResponse).collect(Collectors.toList());
	}

	/**
	 * 控制台租户下拉：平台超管看全部；否则返回当前用户持有租户级 tenant.admin 的租户。
	 */
	public List<TenantResponse> listAccessible() {
		if (authorization.isPlatformAdmin()) {
			return tenantMapper.findAll().stream().map(this::toResponse).collect(Collectors.toList());
		}
		UUID userId = AuthContext.getUserId();
		if (userId == null) {
			throw BusinessException.unauthorized("Authentication required");
		}
		Set<UUID> tenantIds = new LinkedHashSet<>();
		for (Role role : roleMapper.findByUserId(userId)) {
			if (role.getAppId() == null && PlatformAdminAuthorization.isTenantAdminCode(role.getCode())) {
				tenantIds.add(role.getTenantId());
			}
		}
		return tenantIds.stream()
				.map(tenantMapper::findById)
				.filter(Objects::nonNull)
				.map(this::toResponse)
				.collect(Collectors.toList());
	}

	public TenantResponse get(UUID id) {
		authorization.requireTenantAccess(id);
		return toResponse(requireTenant(id));
	}

	@Transactional
	public TenantResponse create(TenantCreateRequest request) {
		authorization.requirePlatformAdmin();
		if (tenantMapper.findByCode(request.getCode().trim()) != null) {
			throw BusinessException.badRequest("Tenant code already exists");
		}
		Tenant tenant = new Tenant();
		tenant.setId(UUID.randomUUID());
		tenant.setCode(request.getCode().trim());
		tenant.setName(request.getName().trim());
		tenant.setStatus("ACTIVE");
		tenantMapper.insert(tenant);
		ensureTenantAdminRole(tenant.getId());
		Tenant created = tenantMapper.findById(tenant.getId());
		adminAuditService.record("tenants", created.getId(), AdminAuditService.CREATE, null, tenantSnapshot(created));
		return toResponse(created);
	}

	/** 每个租户默认具备租户级 tenant.admin，控制台才能勾选授予。 */
	void ensureTenantAdminRole(UUID tenantId) {
		if (roleMapper.findByTenantIdAndCode(tenantId, PlatformAdminAuthorization.ROLE_TENANT_ADMIN) != null) {
			return;
		}
		Role role = new Role();
		role.setId(UUID.randomUUID());
		role.setTenantId(tenantId);
		role.setAppId(null);
		role.setCode(PlatformAdminAuthorization.ROLE_TENANT_ADMIN);
		role.setName("租户管理员");
		role.setDescription("管理本租户内的用户、应用、角色、组织与客户端");
		role.setDataScope("TENANT");
		role.setSource(RoleSources.SYSTEM);
		roleMapper.insert(role);
	}

	@Transactional
	public TenantResponse update(UUID id, TenantUpdateRequest request) {
		authorization.requirePlatformAdmin();
		Tenant tenant = requireTenant(id);
		Map<String, Object> before = tenantSnapshot(tenant);
		if (StringUtils.hasText(request.getCode()) && !request.getCode().equals(tenant.getCode())) {
			Tenant byCode = tenantMapper.findByCode(request.getCode().trim());
			if (byCode != null && !byCode.getId().equals(id)) {
				throw BusinessException.badRequest("Tenant code already exists");
			}
			tenant.setCode(request.getCode().trim());
		}
		if (StringUtils.hasText(request.getName())) {
			tenant.setName(request.getName().trim());
		}
		tenantMapper.update(tenant);
		Tenant updated = tenantMapper.findById(id);
		adminAuditService.record("tenants", id, AdminAuditService.UPDATE, before, tenantSnapshot(updated));
		return toResponse(updated);
	}

	@Transactional
	public TenantResponse updateStatus(UUID id, String status) {
		authorization.requirePlatformAdmin();
		requireValidStatus(status);
		Tenant tenant = requireTenant(id);
		if (PlatformAdminAuthorization.PLATFORM_TENANT_CODE.equals(tenant.getCode()) && !"ACTIVE".equals(status)) {
			// 停用 platform 租户 = 所有平台超管同时失效，管理台再也无人能登录处理
			throw AdminRefusals.refuse(ErrorCodes.LAST_PLATFORM_ADMIN, "tenant.status", "platform-tenant-check", id,
					"tenant:" + id + " " + tenant.getCode(), "platform 租户承载平台超级管理员，不能停用");
		}
		Map<String, Object> before = tenantSnapshot(tenant);
		tenantMapper.updateStatus(id, status);
		principalLiveCache.invalidateTenant(id);
		Tenant updated = tenantMapper.findById(id);
		adminAuditService.record("tenants", id, AdminAuditService.UPDATE, before, tenantSnapshot(updated));
		return toResponse(updated);
	}

	public Tenant requireTenant(UUID id) {
		Tenant tenant = tenantMapper.findById(id);
		if (tenant == null) {
			throw BusinessException.notFound("Tenant not found");
		}
		return tenant;
	}

	/** 租户必须存在且启用：不存在 404，已停用 403（与验票 {@code Tenant is disabled} 文案一致）。 */
	public Tenant requireActiveTenant(UUID id) {
		Tenant tenant = requireTenant(id);
		if (!"ACTIVE".equals(tenant.getStatus())) {
			throw BusinessException.forbidden("Tenant is disabled");
		}
		return tenant;
	}

	public static void requireValidStatus(String status) {
		if (!"ACTIVE".equals(status) && !"DISABLED".equals(status)) {
			throw BusinessException.badRequest("status must be ACTIVE or DISABLED");
		}
	}

	private Map<String, Object> tenantSnapshot(Tenant tenant) {
		return AdminAuditService.snapshot(
				"id", tenant.getId(),
				"code", tenant.getCode(),
				"name", tenant.getName(),
				"status", tenant.getStatus());
	}

	private TenantResponse toResponse(Tenant tenant) {
		TenantResponse response = new TenantResponse();
		response.setId(tenant.getId());
		response.setCode(tenant.getCode());
		response.setName(tenant.getName());
		response.setStatus(tenant.getStatus());
		response.setCreatedAt(tenant.getCreatedAt());
		response.setUpdatedAt(tenant.getUpdatedAt());
		return response;
	}
}
