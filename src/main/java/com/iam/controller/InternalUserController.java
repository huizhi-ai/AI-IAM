package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.InternalOrgUserItem;
import com.iam.dto.PageResponse;
import com.iam.dto.UserExternalIdRequest;
import com.iam.dto.UserExternalIdResponse;
import com.iam.dto.UserResponse;
import com.iam.security.InternalApiAuth;
import com.iam.security.RequireInternalScope;
import com.iam.service.InternalOrgQueryService;
import com.iam.service.UserAdminService;
import com.iam.service.UserExternalIdService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 网关用：按 IAM userId 查用户，以及 IAM 用户与应用外部 ID 的对应关系。
 * {@code X-Internal-Api-Key} 由 {@link com.iam.security.InternalApiKeyInterceptor} 统一校验。
 */
@RestController
@RequestMapping("/api/v1/internal")
@RequiredArgsConstructor
public class InternalUserController {

	private final UserExternalIdService userExternalIdService;
	private final UserAdminService userAdminService;
	private final InternalOrgQueryService internalOrgQueryService;

	@GetMapping("/users")
	@RequireInternalScope(InternalApiAuth.SCOPE_USER_READ)
	public ApiResponse<PageResponse<InternalOrgUserItem>> listOrgUsers(
			@RequestParam(required = false) UUID tenantId,
			@RequestParam(required = false) UUID orgUnitId,
			@RequestParam(required = false, defaultValue = "false") boolean includeSubOrgUnits,
			@RequestParam(required = false, defaultValue = "1") int page,
			@RequestParam(required = false, defaultValue = "200") int size) {
		return ApiResponse.ok(internalOrgQueryService.listActiveOrgUsers(
				tenantId, orgUnitId, includeSubOrgUnits, page, size));
	}

	@GetMapping("/users/{userId}")
	@RequireInternalScope(InternalApiAuth.SCOPE_USER_READ)
	public ApiResponse<UserResponse> getUser(
			@PathVariable UUID userId,
			@RequestParam UUID tenantId,
			@RequestParam String app) {
		return ApiResponse.ok(userAdminService.getInternal(userId, tenantId, app));
	}

	@GetMapping("/users/{userId}/external-ids")
	@RequireInternalScope(InternalApiAuth.SCOPE_EXTERNAL_ID_READ)
	public ApiResponse<List<UserExternalIdResponse>> listByUser(@PathVariable UUID userId) {
		return ApiResponse.ok(userExternalIdService.listInternal(userId));
	}

	/** 应用建好本地账号后写回自己的用户 id。尚无映射时新建；同值幂等；已有映射且值不同时 409，不覆盖。 */
	@PutMapping("/users/{userId}/external-ids")
	@RequireInternalScope(InternalApiAuth.SCOPE_EXTERNAL_ID_WRITE)
	public ApiResponse<UserExternalIdResponse> writeBack(
			@PathVariable UUID userId,
			@RequestBody UserExternalIdRequest request,
			HttpServletRequest httpRequest) {
		return ApiResponse.ok(userExternalIdService.upsertInternal(userId, request, clientIp(httpRequest)));
	}

	/** Prefer the first X-Forwarded-For hop, then the socket remote address. */
	static String clientIp(HttpServletRequest request) {
		String forwarded = request.getHeader("X-Forwarded-For");
		if (StringUtils.hasText(forwarded)) {
			return forwarded.split(",")[0].trim();
		}
		return request.getRemoteAddr();
	}

	@GetMapping("/external-ids")
	@RequireInternalScope(InternalApiAuth.SCOPE_EXTERNAL_ID_READ)
	public ApiResponse<UserExternalIdResponse> find(
			@RequestParam UUID tenantId,
			@RequestParam String system,
			@RequestParam String externalId) {
		return ApiResponse.ok(userExternalIdService.findInternal(tenantId, system, externalId));
	}
}
