package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.AgentApiKeyCreateRequest;
import com.iam.dto.AgentApiKeyResponse;
import com.iam.dto.GatewayScopeItem;
import com.iam.security.RequireTenantAccess;
import com.iam.service.AgentApiKeyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/agent-keys")
@RequireTenantAccess
@RequiredArgsConstructor
public class AgentApiKeyController {

	private final AgentApiKeyService agentApiKeyService;

	@GetMapping
	public ApiResponse<List<AgentApiKeyResponse>> list(@PathVariable UUID tenantId) {
		return ApiResponse.ok(agentApiKeyService.list(tenantId));
	}

	@GetMapping("/scope-catalog")
	public ApiResponse<List<GatewayScopeItem>> scopeCatalog(
			@PathVariable UUID tenantId,
			@RequestParam(required = false) String audience,
			@RequestParam(required = false) UUID userId,
			@RequestParam(required = false) UUID agentId) {
		return ApiResponse.ok(agentApiKeyService.listScopeCatalog(tenantId, audience, userId, agentId));
	}

	@PostMapping
	public ApiResponse<AgentApiKeyResponse> create(@PathVariable UUID tenantId,
			@Valid @RequestBody AgentApiKeyCreateRequest request) {
		return ApiResponse.ok(agentApiKeyService.create(tenantId, request));
	}

	@DeleteMapping("/{id}")
	public ApiResponse<Void> revoke(@PathVariable UUID tenantId, @PathVariable UUID id) {
		agentApiKeyService.revoke(tenantId, id);
		return ApiResponse.ok(null);
	}
}
