package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.AccessDiagnosticResponse;
import com.iam.security.RequireTenantAccess;
import com.iam.service.AccessDiagnosticService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/diagnostics")
@RequireTenantAccess
@RequiredArgsConstructor
public class AccessDiagnosticController {

	private final AccessDiagnosticService diagnosticService;

	@GetMapping("/agent-access")
	public ApiResponse<AccessDiagnosticResponse> diagnoseAgentAccess(
			@PathVariable UUID tenantId,
			@RequestParam(required = false) UUID agentId,
			@RequestParam(required = false) UUID userId,
			@RequestParam(required = false) String audience) {
		return ApiResponse.ok(diagnosticService.diagnoseAgentAccess(tenantId, agentId, userId, audience));
	}
}
