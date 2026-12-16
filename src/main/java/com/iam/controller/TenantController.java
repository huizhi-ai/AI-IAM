package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.StatusUpdateRequest;
import com.iam.dto.TenantCreateRequest;
import com.iam.dto.TenantResponse;
import com.iam.dto.TenantUpdateRequest;
import com.iam.security.RequireConsoleAdmin;
import com.iam.security.RequirePlatformAdmin;
import com.iam.security.RequireTenantAccess;
import com.iam.service.TenantService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 不能加类级 {@link RequirePlatformAdmin}：{@code GET /} 需对租户管理员开放下拉。
 * 新增写接口时务必显式加 {@code @RequirePlatformAdmin}。
 * {@code GET /} 只给管理台管理员（平台超管 / 任一租户的 tenant.admin），普通用户返回 403（以前是 200 + 空列表）。
 */
@RestController
@RequestMapping("/api/v1/tenants")
@RequiredArgsConstructor
public class TenantController {

	private final TenantService tenantService;

	/** 平台超管看全部；租户管理员只看自己可管的租户（供控制台下拉）；其他人 403。 */
	@GetMapping
	@RequireConsoleAdmin
	public ApiResponse<List<TenantResponse>> list() {
		return ApiResponse.ok(tenantService.listAccessible());
	}

	@GetMapping("/{id}")
	@RequireTenantAccess(pathVariable = "id")
	public ApiResponse<TenantResponse> get(@PathVariable UUID id) {
		return ApiResponse.ok(tenantService.get(id));
	}

	@PostMapping
	@RequirePlatformAdmin
	public ApiResponse<TenantResponse> create(@Valid @RequestBody TenantCreateRequest request) {
		return ApiResponse.ok(tenantService.create(request));
	}

	@PutMapping("/{id}")
	@RequirePlatformAdmin
	public ApiResponse<TenantResponse> update(@PathVariable UUID id,
			@RequestBody TenantUpdateRequest request) {
		return ApiResponse.ok(tenantService.update(id, request));
	}

	@PatchMapping("/{id}/status")
	@RequirePlatformAdmin
	public ApiResponse<TenantResponse> updateStatus(@PathVariable UUID id,
			@Valid @RequestBody StatusUpdateRequest request) {
		return ApiResponse.ok(tenantService.updateStatus(id, request.getStatus()));
	}
}
