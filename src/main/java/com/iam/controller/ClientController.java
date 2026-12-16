package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.ClientCreateRequest;
import com.iam.dto.ClientResponse;
import com.iam.dto.ClientUpdateRequest;
import com.iam.security.RequireTenantAccess;
import com.iam.service.ClientAdminService;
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
@RequestMapping("/api/v1/tenants/{tenantId}/clients")
@RequireTenantAccess
@RequiredArgsConstructor
public class ClientController {

	private final ClientAdminService clientAdminService;

	@GetMapping
	public ApiResponse<List<ClientResponse>> list(@PathVariable UUID tenantId) {
		return ApiResponse.ok(clientAdminService.list(tenantId));
	}

	@PostMapping
	public ApiResponse<ClientResponse> create(@PathVariable UUID tenantId,
			@Valid @RequestBody ClientCreateRequest request) {
		return ApiResponse.ok(clientAdminService.create(tenantId, request));
	}

	@PutMapping("/{id}")
	public ApiResponse<ClientResponse> update(@PathVariable UUID tenantId, @PathVariable UUID id,
			@RequestBody ClientUpdateRequest request) {
		return ApiResponse.ok(clientAdminService.update(tenantId, id, request));
	}
}
