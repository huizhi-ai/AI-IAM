package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.AppCreateRequest;
import com.iam.dto.AppResponse;
import com.iam.dto.AppUpdateRequest;
import com.iam.security.RequirePlatformAdmin;
import com.iam.security.RequireTenantAccess;
import com.iam.service.AppAdminService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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
@RequestMapping("/api/v1/tenants/{tenantId}/apps")
@RequireTenantAccess
@RequiredArgsConstructor
public class AppController {

	private final AppAdminService appAdminService;

	@GetMapping
	public ApiResponse<List<AppResponse>> list(@PathVariable UUID tenantId) {
		return ApiResponse.ok(appAdminService.list(tenantId));
	}

	/** 登记应用（含 code）仅平台超管；多租户可开同名产品。 */
	@PostMapping
	@RequirePlatformAdmin
	public ApiResponse<AppResponse> create(@PathVariable UUID tenantId,
			@Valid @RequestBody AppCreateRequest request) {
		return ApiResponse.ok(appAdminService.create(tenantId, request));
	}

	@PutMapping("/{id}")
	public ApiResponse<AppResponse> update(@PathVariable UUID tenantId, @PathVariable UUID id,
			@RequestBody AppUpdateRequest request) {
		return ApiResponse.ok(appAdminService.update(tenantId, id, request));
	}
}
