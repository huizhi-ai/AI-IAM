package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.PermissionGroupCreateRequest;
import com.iam.dto.PermissionGroupResponse;
import com.iam.dto.PermissionGroupUpdateRequest;
import com.iam.security.RequirePlatformAdmin;
import com.iam.service.PermissionGroupAdminService;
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
@RequestMapping("/api/v1/permission-groups")
@RequirePlatformAdmin
@RequiredArgsConstructor
public class PermissionGroupController {

	private final PermissionGroupAdminService permissionGroupAdminService;

	@GetMapping
	public ApiResponse<List<PermissionGroupResponse>> list() {
		return ApiResponse.ok(permissionGroupAdminService.list());
	}

	@GetMapping("/{id}")
	public ApiResponse<PermissionGroupResponse> get(@PathVariable UUID id) {
		return ApiResponse.ok(permissionGroupAdminService.get(id));
	}

	@PostMapping
	public ApiResponse<PermissionGroupResponse> create(@Valid @RequestBody PermissionGroupCreateRequest request) {
		return ApiResponse.ok(permissionGroupAdminService.create(request));
	}

	@PutMapping("/{id}")
	public ApiResponse<PermissionGroupResponse> update(@PathVariable UUID id,
			@RequestBody PermissionGroupUpdateRequest request) {
		return ApiResponse.ok(permissionGroupAdminService.update(id, request));
	}

	@DeleteMapping("/{id}")
	public ApiResponse<Void> delete(@PathVariable UUID id) {
		permissionGroupAdminService.delete(id);
		return ApiResponse.ok(null);
	}
}
