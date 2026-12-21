package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.App;
import com.iam.dto.AppCreateRequest;
import com.iam.dto.AppResponse;
import com.iam.dto.AppUpdateRequest;
import com.iam.mapper.AppMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.TenantMapper;
import com.iam.domain.Tenant;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.PrincipalLiveCache;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AppAdminService {

	private final AppMapper appMapper;
	private final PermissionMapper permissionMapper;
	private final TenantService tenantService;
	private final TenantMapper tenantMapper;
	private final PlatformAdminAuthorization authorization;
	private final AdminAuditService adminAuditService;
	private final PrincipalLiveCache principalLiveCache;

	public List<AppResponse> list(UUID tenantId) {
		authorization.requireTenantAccess(tenantId);
		tenantService.requireTenant(tenantId);
		return appMapper.findByTenantId(tenantId).stream()
				.map(this::toResponse)
				.collect(Collectors.toList());
	}

	/** 全租户应用列表（仅平台管理员），带 tenantCode/tenantName 供跨租户勾选。 */
	public List<AppResponse> listAll() {
		authorization.requirePlatformAdmin();
		List<Tenant> tenants = tenantMapper.findAll();
		Map<UUID, Tenant> tenantById = tenants.stream()
				.collect(Collectors.toMap(Tenant::getId, t -> t));
		return appMapper.findAll().stream()
				.map(app -> {
					AppResponse resp = toResponse(app);
					Tenant t = tenantById.get(app.getTenantId());
					if (t != null) {
						resp.setTenantCode(t.getCode());
						resp.setTenantName(t.getName());
					}
					return resp;
				})
				.collect(Collectors.toList());
	}

	@Transactional
	public AppResponse create(UUID tenantId, AppCreateRequest request) {
		// 应用 code 与权限目录跨租户共享；登记/改 code 仅平台超管，允许多租户开同名产品
		authorization.requirePlatformAdmin();
		tenantService.requireTenant(tenantId);
		String code = request.getCode().trim();
		if (appMapper.findByTenantIdAndCode(tenantId, code) != null) {
			throw BusinessException.badRequest("App code already exists");
		}
		App app = new App();
		app.setId(UUID.randomUUID());
		app.setTenantId(tenantId);
		app.setCode(code);
		app.setName(request.getName().trim());
		app.setDescription(request.getDescription());
		app.setIconUrl(request.getIconUrl());
		app.setSortOrder(request.getSortOrder() == null ? 0 : request.getSortOrder());
		app.setEnabled(request.getEnabled() == null || request.getEnabled());
		appMapper.insert(app);
		App created = appMapper.findById(app.getId());
		adminAuditService.record("apps", created.getId(), AdminAuditService.CREATE, null, appSnapshot(created));
		return toResponse(created);
	}

	@Transactional
	public AppResponse update(UUID tenantId, UUID id, AppUpdateRequest request) {
		authorization.requireTenantAccess(tenantId);
		App app = requireAppInTenant(id, tenantId);
		String previousCode = app.getCode();
		Map<String, Object> before = appSnapshot(app);
		if (StringUtils.hasText(request.getCode())) {
			String next = request.getCode().trim();
			if (!next.equals(app.getCode())) {
				authorization.requirePlatformAdmin();
				App byCode = appMapper.findByTenantIdAndCode(tenantId, next);
				if (byCode != null && !byCode.getId().equals(id)) {
					throw BusinessException.badRequest("App code already exists");
				}
				long owned = permissionMapper.countByAppCode(app.getCode());
				if (owned > 0) {
					throw BusinessException.badRequest(
							"应用编码已有 " + owned + " 个权限码归属（app_code=" + app.getCode()
									+ "，跨租户共享目录也会计入），不能直接改 code；请先调整权限归属或新建应用");
				}
				app.setCode(next);
			}
		}
		if (StringUtils.hasText(request.getName())) {
			app.setName(request.getName().trim());
		}
		if (request.getDescription() != null) {
			app.setDescription(request.getDescription());
		}
		if (request.getIconUrl() != null) {
			app.setIconUrl(request.getIconUrl());
		}
		if (request.getSortOrder() != null) {
			app.setSortOrder(request.getSortOrder());
		}
		if (request.getEnabled() != null) {
			app.setEnabled(request.getEnabled());
		}
		appMapper.update(app);
		principalLiveCache.invalidateProductAccess(tenantId, null, previousCode);
		if (app.getCode() != null && !app.getCode().equals(previousCode)) {
			principalLiveCache.invalidateProductAccess(tenantId, null, app.getCode());
		}
		App updated = appMapper.findById(id);
		adminAuditService.record("apps", id, AdminAuditService.UPDATE, before, appSnapshot(updated));
		return toResponse(updated);
	}

	public App requireAppInTenant(UUID id, UUID tenantId) {
		App app = appMapper.findById(id);
		if (app == null || !tenantId.equals(app.getTenantId())) {
			throw BusinessException.notFound("App not found");
		}
		return app;
	}

	public App requireEnabledAppByCode(UUID tenantId, String code) {
		App app = appMapper.findByTenantIdAndCode(tenantId, code.trim());
		if (app == null || !Boolean.TRUE.equals(app.getEnabled())) {
			throw BusinessException.badRequest("当前租户未开通该应用");
		}
		return app;
	}

	public App requireAppInTenantByCode(UUID tenantId, String code) {
		App app = appMapper.findByTenantIdAndCode(tenantId, code.trim());
		if (app == null || !tenantId.equals(app.getTenantId())) {
			throw BusinessException.notFound("App not found");
		}
		return app;
	}

	private Map<String, Object> appSnapshot(App app) {
		return AdminAuditService.snapshot(
				"id", app.getId(),
				"tenantId", app.getTenantId(),
				"code", app.getCode(),
				"name", app.getName(),
				"enabled", app.getEnabled());
	}

	private AppResponse toResponse(App app) {
		AppResponse response = new AppResponse();
		response.setId(app.getId());
		response.setTenantId(app.getTenantId());
		response.setCode(app.getCode());
		response.setName(app.getName());
		response.setDescription(app.getDescription());
		response.setIconUrl(app.getIconUrl());
		response.setSortOrder(app.getSortOrder());
		response.setEnabled(app.getEnabled());
		response.setCreatedAt(app.getCreatedAt());
		response.setUpdatedAt(app.getUpdatedAt());
		return response;
	}
}
