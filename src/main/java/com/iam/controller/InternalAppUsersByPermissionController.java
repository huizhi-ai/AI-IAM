package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.AppUsersByPermissionResponse;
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
 * 业务系统用：按权限码列出本租户已开通该应用、且有效持有该权限的活跃用户。
 * <p>与 {@code /users/{id}/visible-users} 不同：本接口<strong>不</strong>按调用方数据范围裁剪，
 * 供钉钉通知人等「凡有示例应用权限皆可选」场景。{@code X-Internal-Api-Key} 鉴权。
 */
@RestController
@RequestMapping("/api/v1/internal/apps/{appCode}")
@RequireInternalScope(InternalApiAuth.SCOPE_ACCESS_READ)
@RequiredArgsConstructor
public class InternalAppUsersByPermissionController {

	private final AppAccessQueryService appAccessQueryService;

	@GetMapping("/users-by-permission")
	public ApiResponse<AppUsersByPermissionResponse> usersByPermission(
			@PathVariable String appCode,
			@RequestParam UUID tenantId,
			@RequestParam(required = false) String permissionCode) {
		return ApiResponse.ok(appAccessQueryService.listUsersByPermission(tenantId, appCode, permissionCode));
	}
}
