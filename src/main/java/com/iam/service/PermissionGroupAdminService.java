package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.Permission;
import com.iam.domain.PermissionGroup;
import com.iam.dto.PermissionGroupCreateRequest;
import com.iam.dto.PermissionGroupResponse;
import com.iam.dto.PermissionGroupUpdateRequest;
import com.iam.mapper.PermissionGroupMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RolePermissionGroupMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.PrivilegedScopes;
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
public class PermissionGroupAdminService {

	private final PermissionGroupMapper permissionGroupMapper;
	private final PermissionMapper permissionMapper;
	private final RolePermissionGroupMapper rolePermissionGroupMapper;
	private final PlatformAdminAuthorization authorization;
	private final AdminAuditService adminAuditService;

	public List<PermissionGroupResponse> list() {
		authorization.requirePlatformAdmin();
		return permissionGroupMapper.findAll().stream().map(this::toResponse).collect(Collectors.toList());
	}

	public PermissionGroupResponse get(UUID id) {
		authorization.requirePlatformAdmin();
		PermissionGroup group = permissionGroupMapper.findById(id);
		if (group == null) {
			throw BusinessException.notFound("Permission group not found");
		}
		return toResponse(group);
	}

	@Transactional
	public PermissionGroupResponse create(PermissionGroupCreateRequest request) {
		authorization.requirePlatformAdmin();
		String code = request.getCode().trim();
		if (permissionGroupMapper.findByCode(code) != null) {
			throw BusinessException.badRequest("Permission group code already exists");
		}
		PermissionGroup group = new PermissionGroup();
		group.setId(UUID.randomUUID());
		group.setCode(code);
		group.setName(request.getName().trim());
		group.setDescription(request.getDescription());
		permissionGroupMapper.insert(group);
		replaceItems(group.getId(), request.getPermissionCodes());
		PermissionGroup created = permissionGroupMapper.findById(group.getId());
		adminAuditService.record("permission_groups", created.getId(), AdminAuditService.CREATE, null,
				groupSnapshot(created));
		return toResponse(created);
	}

	@Transactional
	public PermissionGroupResponse update(UUID id, PermissionGroupUpdateRequest request) {
		authorization.requirePlatformAdmin();
		PermissionGroup group = permissionGroupMapper.findById(id);
		if (group == null) {
			throw BusinessException.notFound("Permission group not found");
		}
		Map<String, Object> before = groupSnapshot(group);
		if (StringUtils.hasText(request.getName())) {
			group.setName(request.getName().trim());
		}
		if (request.getDescription() != null) {
			group.setDescription(request.getDescription());
		}
		permissionGroupMapper.update(group);
		if (request.getPermissionCodes() != null) {
			replaceItems(id, request.getPermissionCodes());
		}
		PermissionGroup updated = permissionGroupMapper.findById(id);
		adminAuditService.record("permission_groups", id, AdminAuditService.UPDATE, before, groupSnapshot(updated));
		return toResponse(updated);
	}

	/**
	 * 删除套餐组：先解绑所有角色引用，再删组（permission_group_items 有 ON DELETE CASCADE）。
	 */
	@Transactional
	public void delete(UUID id) {
		authorization.requirePlatformAdmin();
		PermissionGroup group = permissionGroupMapper.findById(id);
		if (group == null) {
			throw BusinessException.notFound("Permission group not found");
		}
		Map<String, Object> before = groupSnapshot(group);
		List<String> roleCodes = rolePermissionGroupMapper.findRoleCodesByGroupId(id);
		int unbound = rolePermissionGroupMapper.deleteByGroupId(id);
		permissionGroupMapper.deleteById(id);
		adminAuditService.record("permission_groups", id, AdminAuditService.DELETE, before,
				AdminAuditService.snapshot(
						"id", id,
						"code", group.getCode(),
						"unboundRoleCount", unbound,
						"unboundRoleCodes", roleCodes));
	}

	private void replaceItems(UUID groupId, List<String> permissionCodes) {
		// 控制台只编辑 MENU/BUTTON，请求里往往不带存量 API；必须无条件回插，避免保存一次就清空示例应用等纯 API 套餐
		List<Permission> previous = permissionGroupMapper.findPermissionsByGroupId(groupId);
		java.util.Set<String> previousCodes = previous.stream()
				.map(Permission::getCode)
				.filter(StringUtils::hasText)
				.collect(Collectors.toSet());
		List<Permission> previousApi = previous.stream()
				.filter(PermissionGroupAdminService::isApi)
				.toList();
		permissionGroupMapper.deleteItemsByGroupId(groupId);
		java.util.LinkedHashSet<String> inserted = new java.util.LinkedHashSet<>();
		if (permissionCodes != null) {
			for (String code : permissionCodes) {
				if (!StringUtils.hasText(code)) {
					continue;
				}
				Permission permission = permissionMapper.findByCode(code.trim());
				if (permission == null) {
					throw BusinessException.notFound("Permission not found: " + code);
				}
				if (isPrivilegedPermission(permission)) {
					throw BusinessException.badRequest("Permission cannot be added to a permission group: " + code);
				}
				String kind = permission.getKind() == null ? "" : permission.getKind().trim();
				boolean allowDirectAdd = "MENU".equalsIgnoreCase(kind)
						|| "BUTTON".equalsIgnoreCase(kind)
						|| "SCOPE".equalsIgnoreCase(kind);
				if (isApi(permission)) {
					if (!previousCodes.contains(permission.getCode())) {
						throw BusinessException.badRequest(
								"权限套餐组新增只收录 MENU/BUTTON/SCOPE；存量 API 可保留，不能新加: " + code);
					}
					permissionGroupMapper.insertItem(groupId, permission.getId());
					inserted.add(permission.getCode());
					continue;
				}
				if (!allowDirectAdd) {
					throw BusinessException.badRequest(
							"权限套餐组只收录 MENU/BUTTON/SCOPE；API 请绑定到菜单或按钮: " + code);
				}
				permissionGroupMapper.insertItem(groupId, permission.getId());
				inserted.add(permission.getCode());
			}
		}
		for (Permission prev : previousApi) {
			if (prev.getCode() != null && inserted.add(prev.getCode())) {
				permissionGroupMapper.insertItem(groupId, prev.getId());
			}
		}
	}

	private static boolean isPrivilegedPermission(Permission permission) {
		return PrivilegedScopes.isPrivileged(permission.getCode())
				|| Boolean.TRUE.equals(permission.getPrivilegedMachineOnly());
	}

	private static boolean isApi(Permission permission) {
		String kind = permission.getKind() == null ? "" : permission.getKind().trim();
		return "API".equalsIgnoreCase(kind);
	}

	private Map<String, Object> groupSnapshot(PermissionGroup group) {
		List<String> codes = permissionGroupMapper.findPermissionsByGroupId(group.getId()).stream()
				.map(Permission::getCode)
				.sorted()
				.toList();
		return AdminAuditService.snapshot(
				"id", group.getId(),
				"code", group.getCode(),
				"name", group.getName(),
				"description", group.getDescription(),
				"permissionCodes", codes);
	}

	private PermissionGroupResponse toResponse(PermissionGroup group) {
		PermissionGroupResponse response = new PermissionGroupResponse();
		response.setId(group.getId());
		response.setCode(group.getCode());
		response.setName(group.getName());
		response.setDescription(group.getDescription());
		response.setPermissionCodes(permissionGroupMapper.findPermissionsByGroupId(group.getId()).stream()
				.map(Permission::getCode)
				.collect(Collectors.toList()));
		response.setCreatedAt(group.getCreatedAt());
		response.setUpdatedAt(group.getUpdatedAt());
		return response;
	}
}
