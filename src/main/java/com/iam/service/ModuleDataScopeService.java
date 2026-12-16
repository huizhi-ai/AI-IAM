package com.iam.service;

import com.iam.domain.Permission;
import com.iam.domain.Role;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RoleMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 读库算出用户在某应用下每个模块的数据范围（{@code dataScopes}）。只读。
 * 每个直接持有的角色（本应用 + 租户级）以自己的 data_scope 参与，权限码取它自己 + includes_role 链上祖先的生效码。
 */
@Service
@RequiredArgsConstructor
public class ModuleDataScopeService {

	private final RoleMapper roleMapper;
	private final PermissionMapper permissionMapper;

	/** @param roles 用户直接持有的角色（{@code RoleMapper#findByTenantIdAndUserIdForApp}） */
	public Map<String, String> compute(String appCode, List<Role> roles) {
		if (AppPermissionModules.moduleKeys(appCode).isEmpty()) {
			return ModuleDataScopes.widestByModule(appCode, List.of());
		}
		Map<UUID, Set<String>> ownCodes = new HashMap<>();
		List<ModuleDataScopes.RoleCodes> entries = new ArrayList<>();
		for (Role role : roles == null ? List.<Role>of() : roles) {
			if (role == null || role.getId() == null) {
				continue;
			}
			Set<String> codes = new LinkedHashSet<>();
			Set<UUID> visited = new HashSet<>();
			Role current = role;
			while (current != null && current.getId() != null && visited.add(current.getId())) {
				codes.addAll(ownCodes.computeIfAbsent(current.getId(), this::loadOwnCodes));
				current = current.getIncludesRoleId() == null ? null : roleMapper.findById(current.getIncludesRoleId());
			}
			entries.add(new ModuleDataScopes.RoleCodes(role.getDataScope(), codes));
		}
		return ModuleDataScopes.widestByModule(appCode, entries);
	}

	private Set<String> loadOwnCodes(UUID roleId) {
		Set<String> codes = new LinkedHashSet<>();
		List<Permission> permissions = permissionMapper.findEffectiveByRoleId(roleId);
		if (permissions != null) {
			for (Permission permission : permissions) {
				if (permission != null && StringUtils.hasText(permission.getCode())) {
					codes.add(permission.getCode());
				}
			}
		}
		return codes;
	}
}
