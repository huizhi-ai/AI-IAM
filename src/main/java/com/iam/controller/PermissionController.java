package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.AssignApiBindingsRequest;
import com.iam.dto.PermissionCatalogTenant;
import com.iam.dto.PermissionCreateRequest;
import com.iam.dto.PermissionDetailResponse;
import com.iam.dto.PermissionResponse;
import com.iam.dto.PermissionUpdateRequest;
import com.iam.security.RequirePlatformAdmin;
import com.iam.service.PermissionAdminService;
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
@RequestMapping("/api/v1/permissions")
@RequirePlatformAdmin
@RequiredArgsConstructor
public class PermissionController {

	private final PermissionAdminService permissionAdminService;

	@GetMapping
	public ApiResponse<List<PermissionResponse>> list() {
		return ApiResponse.ok(permissionAdminService.list());
	}

	@GetMapping("/catalog")
	public ApiResponse<List<PermissionCatalogTenant>> catalog() {
		return ApiResponse.ok(permissionAdminService.catalog());
	}

	@GetMapping("/{id}")
	public ApiResponse<PermissionDetailResponse> get(@PathVariable UUID id) {
		return ApiResponse.ok(permissionAdminService.get(id));
	}

	@PostMapping
	public ApiResponse<PermissionResponse> create(@Valid @RequestBody PermissionCreateRequest request) {
		return ApiResponse.ok(permissionAdminService.create(request));
	}

	/** 编辑 name / kind / description / appCode；code 不可改。 */
	@PutMapping("/{id}")
	public ApiResponse<PermissionResponse> update(@PathVariable UUID id,
			@Valid @RequestBody PermissionUpdateRequest request) {
		return ApiResponse.ok(permissionAdminService.update(id, request));
	}

	/** 删除权限码；仍被角色 / 权限组 / 客户端 / Agent Key 引用时拒绝（HTTP 409，message 列出引用方）。 */
	@DeleteMapping("/{id}")
	public ApiResponse<Void> delete(@PathVariable UUID id) {
		permissionAdminService.delete(id);
		return ApiResponse.ok(null);
	}

	@GetMapping("/{id}/api-bindings")
	public ApiResponse<List<PermissionResponse>> listApiBindings(@PathVariable UUID id) {
		return ApiResponse.ok(permissionAdminService.listApiBindings(id));
	}

	@PutMapping("/{id}/api-bindings")
	public ApiResponse<PermissionResponse> replaceApiBindings(@PathVariable UUID id,
			@Valid @RequestBody AssignApiBindingsRequest request) {
		return ApiResponse.ok(permissionAdminService.replaceApiBindings(id, request));
	}
}
