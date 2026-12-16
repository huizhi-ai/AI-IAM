package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.InternalOrgUnitResponse;
import com.iam.security.InternalApiAuth;
import com.iam.security.RequireInternalScope;
import com.iam.service.InternalOrgQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 业务系统用：查询租户启用中的组织树。{@code X-Internal-Api-Key} 由 InternalApiKeyInterceptor 统一校验。
 */
@RestController
@RequestMapping("/api/v1/internal/tenants/{tenantId}/org-units")
@RequireInternalScope(InternalApiAuth.SCOPE_ORG_READ)
@RequiredArgsConstructor
public class InternalOrgUnitController {

	private final InternalOrgQueryService internalOrgQueryService;

	@GetMapping
	public ApiResponse<List<InternalOrgUnitResponse>> listTree(
			@PathVariable UUID tenantId,
			@RequestParam(required = false, defaultValue = "false") boolean nonEmptyOnly,
			@RequestParam(required = false) String appCode) {
		return ApiResponse.ok(internalOrgQueryService.listActiveTree(tenantId, nonEmptyOnly, appCode));
	}
}
