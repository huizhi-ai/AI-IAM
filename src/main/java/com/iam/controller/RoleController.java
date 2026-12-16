package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.AssignPermissionGroupsRequest;
import com.iam.dto.AssignPermissionsRequest;
import com.iam.dto.RoleCreateRequest;
import com.iam.dto.RoleResponse;
import com.iam.dto.RoleUpdateRequest;
import com.iam.security.RequireTenantAccess;
import com.iam.service.RoleAdminService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/roles")
@RequireTenantAccess
@RequiredArgsConstructor
public class RoleController {

	private final RoleAdminService roleAdminService;

	@GetMapping
	public ApiResponse<List<RoleResponse>> list(@PathVariable UUID tenantId) {
		return ApiResponse.ok(roleAdminService.list(tenantId));
	}

	@PostMapping
	public ApiResponse<RoleResponse> create(@PathVariable UUID tenantId,
			@Valid @RequestBody RoleCreateRequest request) {
		return ApiResponse.ok(roleAdminService.create(tenantId, request));
	}

	@PutMapping("/{id}")
	public ApiResponse<RoleResponse> update(@PathVariable UUID tenantId, @PathVariable UUID id,
			@RequestBody RoleUpdateRequest request) {
		return ApiResponse.ok(roleAdminService.update(tenantId, id, request));
	}

	/**
	 * 删除角色。系统内置角色、仍分配给用户、被其他角色继承时拒绝（HTTP 409，message 为中文原因）。
	 * 角色上的权限码 / 权限组绑定随角色一起删除。
	 */
	@DeleteMapping("/{id}")
	public ApiResponse<Void> delete(@PathVariable UUID tenantId, @PathVariable UUID id) {
		roleAdminService.delete(tenantId, id);
		return ApiResponse.ok(null);
	}

	@PostMapping("/{id}/permissions")
	public ApiResponse<RoleResponse> assignPermissions(@PathVariable UUID tenantId, @PathVariable UUID id,
			@Valid @RequestBody AssignPermissionsRequest request) {
		return ApiResponse.ok(roleAdminService.assignPermissions(tenantId, id, request));
	}

	@PostMapping("/{id}/permission-groups")
	public ApiResponse<RoleResponse> assignPermissionGroups(@PathVariable UUID tenantId, @PathVariable UUID id,
			@Valid @RequestBody AssignPermissionGroupsRequest request) {
		return ApiResponse.ok(roleAdminService.assignPermissionGroups(tenantId, id, request));
	}
}
