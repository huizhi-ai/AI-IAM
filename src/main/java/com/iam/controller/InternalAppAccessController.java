package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.AppUserAccessResponse;
import com.iam.dto.AppVisibleUsersResponse;
import com.iam.security.InternalApiAuth;
import com.iam.security.RequireInternalScope;
import com.iam.service.AppAccessQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * 业务系统用：查某用户在某应用下的权限码/数据范围，以及按数据范围可见的成员 IAM userId。
 * 只读、新增路径，不影响现有接口。{@code X-Internal-Api-Key} 由 InternalApiKeyInterceptor 统一校验。
 */
@RestController
@RequestMapping("/api/v1/internal/apps/{appCode}/users/{userId}")
@RequireInternalScope(InternalApiAuth.SCOPE_ACCESS_READ)
@RequiredArgsConstructor
public class InternalAppAccessController {

	private final AppAccessQueryService appAccessQueryService;

	@GetMapping("/access")
	public ApiResponse<AppUserAccessResponse> access(
			@PathVariable String appCode,
			@PathVariable UUID userId,
			@RequestParam UUID tenantId) {
		return ApiResponse.ok(appAccessQueryService.getAccess(tenantId, appCode, userId));
	}

	@GetMapping("/visible-users")
	public ApiResponse<AppVisibleUsersResponse> visibleUsers(
			@PathVariable String appCode,
			@PathVariable UUID userId,
			@RequestParam UUID tenantId,
			@RequestParam(required = false) String module) {
		return ApiResponse.ok(appAccessQueryService.getVisibleUsers(tenantId, appCode, userId, module));
	}
}
