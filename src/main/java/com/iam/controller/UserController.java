package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.AssignAppRequest;
import com.iam.dto.AssignRoleRequest;
import com.iam.dto.DingTalkIdentityBindingRequest;
import com.iam.dto.DingTalkIdentityBindingResponse;
import com.iam.dto.SetPasswordRequest;
import com.iam.dto.StatusUpdateRequest;
import com.iam.dto.UserCreateRequest;
import com.iam.dto.UserExternalIdRequest;
import com.iam.dto.UserExternalIdResponse;
import com.iam.dto.UserResponse;
import com.iam.dto.UserUpdateRequest;
import com.iam.dto.PageResponse;
import com.iam.security.RequireConsoleAdmin;
import com.iam.security.RequirePlatformAdmin;
import com.iam.service.UserAdminService;
import com.iam.service.UserExternalIdService;
import com.iam.service.UserHardDeleteService;
import com.iam.service.DingTalkIdentityBindingService;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 管理台「用户与访问」。类级 {@link RequireConsoleAdmin}：只有平台超管或租户管理员能进来，
 * service 层仍按目标用户所在租户细查（{@code requireWriteAccess} 等），方法级 {@link RequirePlatformAdmin} 优先。
 */
@RestController
@RequestMapping("/api/v1/users")
@RequireConsoleAdmin
@RequiredArgsConstructor
public class UserController {

	private final UserAdminService userAdminService;
	private final UserExternalIdService userExternalIdService;
	private final DingTalkIdentityBindingService dingTalkIdentityBindingService;
	private final UserHardDeleteService userHardDeleteService;

	@GetMapping
	public ApiResponse<PageResponse<UserResponse>> list(
			@RequestParam(required = false) UUID tenantId,
			@RequestParam(required = false) String keyword,
			@RequestParam(required = false) UUID orgUnitId,
			@RequestParam(required = false, defaultValue = "false") boolean includeSubOrgUnits,
			@RequestParam(required = false, defaultValue = "1") int page,
			@RequestParam(required = false, defaultValue = "20") int size) {
		return ApiResponse.ok(userAdminService.listPage(tenantId, keyword, orgUnitId, includeSubOrgUnits, page, size));
	}

	@GetMapping("/{id}")
	public ApiResponse<UserResponse> get(@PathVariable UUID id) {
		return ApiResponse.ok(userAdminService.get(id));
	}

	@PostMapping
	public ApiResponse<UserResponse> create(@Valid @RequestBody UserCreateRequest request) {
		return ApiResponse.ok(userAdminService.create(request));
	}

	@PutMapping("/{id}")
	public ApiResponse<UserResponse> update(@PathVariable UUID id, @RequestBody UserUpdateRequest request) {
		return ApiResponse.ok(userAdminService.update(id, request));
	}

	/**
	 * 测试用：物理删除用户及其 IAM 记录（审计保留）。只有平台超管，且 IAM_USER_HARD_DELETE_ENABLED=true 才可用，
	 * 关闭时 404。confirmEmail 必须是目标用户的邮箱（前端二次确认时手输）。
	 */
	@DeleteMapping("/{id}")
	@RequirePlatformAdmin
	public ApiResponse<Map<String, Integer>> hardDelete(@PathVariable UUID id,
			@RequestParam(required = false) String confirmEmail) {
		return ApiResponse.ok(userHardDeleteService.hardDelete(id, confirmEmail));
	}

	@PatchMapping("/{id}/status")
	public ApiResponse<UserResponse> updateStatus(@PathVariable UUID id,
			@Valid @RequestBody StatusUpdateRequest request) {
		return ApiResponse.ok(userAdminService.updateStatus(id, request.getStatus()));
	}

	/** 租户管理员可重置本租户用户密码；钉钉绑定等平台能力仍见下方 @RequirePlatformAdmin。 */
	@PostMapping("/{id}/password")
	public ApiResponse<UserResponse> setPassword(@PathVariable UUID id,
			@Valid @RequestBody SetPasswordRequest request) {
		return ApiResponse.ok(userAdminService.setPassword(id, request.getPassword()));
	}

	@PostMapping("/{id}/roles")
	public ApiResponse<UserResponse> assignRole(@PathVariable UUID id,
			@Valid @RequestBody AssignRoleRequest request) {
		return ApiResponse.ok(userAdminService.assignRole(id, request));
	}

	@DeleteMapping("/{id}/roles")
	public ApiResponse<UserResponse> removeRole(@PathVariable UUID id,
			@RequestParam UUID tenantId,
			@RequestParam String roleCode,
			@RequestParam(required = false) String appCode) {
		return ApiResponse.ok(userAdminService.removeRole(id, tenantId, roleCode, appCode));
	}

	@PostMapping("/{id}/apps")
	public ApiResponse<UserResponse> assignApp(@PathVariable UUID id,
			@Valid @RequestBody AssignAppRequest request) {
		return ApiResponse.ok(userAdminService.assignApp(id, request));
	}

	@DeleteMapping("/{id}/apps")
	public ApiResponse<UserResponse> removeApp(@PathVariable UUID id,
			@RequestParam UUID tenantId,
			@RequestParam String appCode) {
		return ApiResponse.ok(userAdminService.removeApp(id, tenantId, appCode));
	}

	@GetMapping("/{id}/external-ids")
	public ApiResponse<List<UserExternalIdResponse>> listExternalIds(
			@PathVariable UUID id,
			@RequestParam(required = false) UUID tenantId) {
		return ApiResponse.ok(userExternalIdService.list(id, tenantId));
	}

	@PutMapping("/{id}/external-ids")
	public ApiResponse<UserExternalIdResponse> upsertExternalId(@PathVariable UUID id,
			@Valid @RequestBody UserExternalIdRequest request) {
		return ApiResponse.ok(userExternalIdService.upsert(id, request));
	}

	@DeleteMapping("/{id}/external-ids")
	public ApiResponse<Void> deleteExternalId(@PathVariable UUID id,
			@RequestParam UUID tenantId,
			@RequestParam String system) {
		userExternalIdService.delete(id, tenantId, system);
		return ApiResponse.ok(null);
	}

	@GetMapping("/{id}/federated-identities/dingtalk")
	@RequirePlatformAdmin
	public ApiResponse<DingTalkIdentityBindingResponse> getDingTalkIdentity(@PathVariable UUID id) {
		return ApiResponse.ok(dingTalkIdentityBindingService.get(id));
	}

	@PutMapping("/{id}/federated-identities/dingtalk")
	@RequirePlatformAdmin
	public ApiResponse<DingTalkIdentityBindingResponse> bindDingTalkIdentity(
			@PathVariable UUID id,
			@Valid @RequestBody DingTalkIdentityBindingRequest request) {
		return ApiResponse.ok(dingTalkIdentityBindingService.bind(id, request));
	}

	@DeleteMapping("/{id}/federated-identities/dingtalk")
	@RequirePlatformAdmin
	public ApiResponse<Void> unbindDingTalkIdentity(@PathVariable UUID id) {
		dingTalkIdentityBindingService.unbind(id);
		return ApiResponse.ok(null);
	}
}
