package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.DelegatedAddMemberRequest;
import com.iam.dto.DelegatedMemberItem;
import com.iam.dto.DelegatedMemberLookupResponse;
import com.iam.dto.DelegatedPermissionItem;
import com.iam.dto.DelegatedReplaceRolesRequest;
import com.iam.dto.DelegatedRoleCreateRequest;
import com.iam.dto.DelegatedRoleDetail;
import com.iam.dto.DelegatedRoleItem;
import com.iam.dto.DelegatedRoleUpdateRequest;
import com.iam.security.AuthContext;
import com.iam.security.InternalApiAuth;
import com.iam.security.RequireInternalScope;
import com.iam.service.AppDelegatedAdminService;
import com.iam.service.AppDelegatedRoleService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 业务系统「角色权限」页委托管理。{@code X-Internal-Api-Key} 由 InternalApiKeyInterceptor 统一校验。
 * 操作人由 query {@code operatorUserId} 指定，审计记为该用户。
 */
@RestController
@RequestMapping("/api/v1/internal/apps/{appCode}/delegated")
@RequireInternalScope(InternalApiAuth.SCOPE_DELEGATED_MANAGE)
@RequiredArgsConstructor
public class InternalAppDelegatedAdminController {

	private final AppDelegatedAdminService appDelegatedAdminService;
	private final AppDelegatedRoleService appDelegatedRoleService;

	@GetMapping("/permissions")
	public ApiResponse<List<DelegatedPermissionItem>> permissions(
			@PathVariable String appCode,
			@RequestParam UUID tenantId,
			@RequestParam UUID operatorUserId,
			HttpServletRequest request) {
		bindOperator(request, tenantId, operatorUserId, appCode);
		return ApiResponse.ok(appDelegatedAdminService.listPermissions(tenantId, appCode, operatorUserId));
	}

	@GetMapping("/roles")
	public ApiResponse<List<DelegatedRoleItem>> roles(
			@PathVariable String appCode,
			@RequestParam UUID tenantId,
			@RequestParam UUID operatorUserId,
			HttpServletRequest request) {
		bindOperator(request, tenantId, operatorUserId, appCode);
		return ApiResponse.ok(appDelegatedAdminService.listRoles(tenantId, appCode, operatorUserId));
	}

	/**
	 * 角色管理页列表：隐藏本应用 admin/user 和租户级角色，只返回权限码 ⊆ 操作人、范围不宽于操作人的角色，
	 * 返回详情结构。默认的 {@code GET /roles}（成员授权下拉用）保持不变。
	 */
	@GetMapping(value = "/roles", params = "view=manage")
	public ApiResponse<List<DelegatedRoleDetail>> manageableRoles(
			@PathVariable String appCode,
			@RequestParam UUID tenantId,
			@RequestParam UUID operatorUserId,
			HttpServletRequest request) {
		bindOperator(request, tenantId, operatorUserId, appCode);
		return ApiResponse.ok(appDelegatedRoleService.listManageableRoles(tenantId, appCode, operatorUserId));
	}

	@GetMapping("/roles/{roleId}")
	public ApiResponse<DelegatedRoleDetail> role(
			@PathVariable String appCode,
			@PathVariable UUID roleId,
			@RequestParam UUID tenantId,
			@RequestParam UUID operatorUserId,
			HttpServletRequest request) {
		bindOperator(request, tenantId, operatorUserId, appCode);
		return ApiResponse.ok(appDelegatedRoleService.getRole(tenantId, appCode, operatorUserId, roleId));
	}

	@PostMapping("/roles")
	public ApiResponse<DelegatedRoleDetail> createRole(
			@PathVariable String appCode,
			@RequestParam UUID tenantId,
			@RequestParam UUID operatorUserId,
			@RequestBody DelegatedRoleCreateRequest requestBody,
			HttpServletRequest request) {
		bindOperator(request, tenantId, operatorUserId, appCode);
		return ApiResponse.ok(appDelegatedRoleService.createRole(tenantId, appCode, operatorUserId, requestBody));
	}

	@PutMapping("/roles/{roleId}")
	public ApiResponse<DelegatedRoleDetail> updateRole(
			@PathVariable String appCode,
			@PathVariable UUID roleId,
			@RequestParam UUID tenantId,
			@RequestParam UUID operatorUserId,
			@RequestBody DelegatedRoleUpdateRequest requestBody,
			HttpServletRequest request) {
		bindOperator(request, tenantId, operatorUserId, appCode);
		return ApiResponse.ok(appDelegatedRoleService.updateRole(tenantId, appCode, operatorUserId, roleId, requestBody));
	}

	@DeleteMapping("/roles/{roleId}")
	public ApiResponse<Void> deleteRole(
			@PathVariable String appCode,
			@PathVariable UUID roleId,
			@RequestParam UUID tenantId,
			@RequestParam UUID operatorUserId,
			HttpServletRequest request) {
		bindOperator(request, tenantId, operatorUserId, appCode);
		appDelegatedRoleService.deleteRole(tenantId, appCode, operatorUserId, roleId);
		return ApiResponse.ok(null);
	}

	@GetMapping("/members")
	public ApiResponse<List<DelegatedMemberItem>> members(
			@PathVariable String appCode,
			@RequestParam UUID tenantId,
			@RequestParam UUID operatorUserId,
			@RequestParam(required = false) String email,
			HttpServletRequest request) {
		bindOperator(request, tenantId, operatorUserId, appCode);
		return ApiResponse.ok(appDelegatedAdminService.listMembers(tenantId, appCode, operatorUserId, email));
	}

	@GetMapping("/members/lookup")
	public ApiResponse<DelegatedMemberLookupResponse> lookup(
			@PathVariable String appCode,
			@RequestParam UUID tenantId,
			@RequestParam UUID operatorUserId,
			@RequestParam String email,
			HttpServletRequest request) {
		bindOperator(request, tenantId, operatorUserId, appCode);
		return ApiResponse.ok(appDelegatedAdminService.lookupMember(tenantId, appCode, operatorUserId, email));
	}

	@PostMapping("/members")
	public ApiResponse<DelegatedMemberItem> addMember(
			@PathVariable String appCode,
			@RequestParam UUID tenantId,
			@RequestParam UUID operatorUserId,
			@RequestBody DelegatedAddMemberRequest requestBody,
			HttpServletRequest request) {
		bindOperator(request, tenantId, operatorUserId, appCode);
		return ApiResponse.ok(appDelegatedAdminService.addMember(tenantId, appCode, operatorUserId, requestBody));
	}

	@PutMapping("/members/{userId}/roles")
	public ApiResponse<DelegatedMemberItem> replaceRoles(
			@PathVariable String appCode,
			@PathVariable UUID userId,
			@RequestParam UUID tenantId,
			@RequestParam UUID operatorUserId,
			@RequestBody DelegatedReplaceRolesRequest requestBody,
			HttpServletRequest request) {
		bindOperator(request, tenantId, operatorUserId, appCode);
		return ApiResponse.ok(appDelegatedAdminService.replaceRoles(tenantId, appCode, operatorUserId, userId, requestBody));
	}

	@DeleteMapping("/members/{userId}")
	public ApiResponse<Void> removeMember(
			@PathVariable String appCode,
			@PathVariable UUID userId,
			@RequestParam UUID tenantId,
			@RequestParam UUID operatorUserId,
			HttpServletRequest request) {
		bindOperator(request, tenantId, operatorUserId, appCode);
		appDelegatedAdminService.removeMember(tenantId, appCode, operatorUserId, userId);
		return ApiResponse.ok(null);
	}

	private void bindOperator(HttpServletRequest request, UUID tenantId, UUID operatorUserId, String appCode) {
		AuthContext.setUserId(request, operatorUserId);
		AuthContext.setTenantId(request, tenantId);
		AuthContext.setApp(request, appCode);
	}
}
