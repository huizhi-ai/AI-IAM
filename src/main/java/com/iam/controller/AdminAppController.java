package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.AppResponse;
import com.iam.security.RequirePlatformAdmin;
import com.iam.service.AppAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 跨租户应用视图，供平台管理员在「编辑用户 → 应用与角色」中跨租户勾选。
 * 仅平台管理员可调；tenant.admin 仍走 /api/v1/tenants/{tenantId}/apps。
 */
@RestController
@RequestMapping("/api/v1/apps")
@RequirePlatformAdmin
@RequiredArgsConstructor
public class AdminAppController {

	private final AppAdminService appAdminService;

	@GetMapping
	public ApiResponse<List<AppResponse>> listAll() {
		return ApiResponse.ok(appAdminService.listAll());
	}
}
