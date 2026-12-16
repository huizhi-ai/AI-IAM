package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.AgentRequest;
import com.iam.dto.AgentResponse;
import com.iam.security.RequireTenantAccess;
import com.iam.service.AgentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/agents")
@RequireTenantAccess
@RequiredArgsConstructor
public class AgentController {

	private final AgentService agentService;

	@GetMapping
	public ApiResponse<List<AgentResponse>> list(@PathVariable UUID tenantId) {
		return ApiResponse.ok(agentService.list(tenantId));
	}

	@PostMapping
	public ApiResponse<AgentResponse> create(@PathVariable UUID tenantId,
			@Valid @RequestBody AgentRequest request) {
		return ApiResponse.ok(agentService.create(tenantId, request));
	}

	@PutMapping("/{id}")
	public ApiResponse<AgentResponse> update(@PathVariable UUID tenantId, @PathVariable UUID id,
			@Valid @RequestBody AgentRequest request) {
		return ApiResponse.ok(agentService.update(tenantId, id, request));
	}

	@PatchMapping("/{id}/status")
	public ApiResponse<AgentResponse> updateStatus(@PathVariable UUID tenantId, @PathVariable UUID id,
			@RequestBody Map<String, String> body) {
		return ApiResponse.ok(agentService.updateStatus(tenantId, id, body != null ? body.get("status") : null));
	}

	@DeleteMapping("/{id}")
	public ApiResponse<Void> delete(@PathVariable UUID tenantId, @PathVariable UUID id) {
		agentService.delete(tenantId, id);
		return ApiResponse.ok(null);
	}
}
