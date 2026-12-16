package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.OrgUnitCreateRequest;
import com.iam.dto.OrgUnitResponse;
import com.iam.dto.OrgUnitUpdateRequest;
import com.iam.security.RequireTenantAccess;
import com.iam.service.OrgUnitMemberService;
import com.iam.service.OrgUnitService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/org-units")
@RequireTenantAccess
@RequiredArgsConstructor
public class OrgUnitController {

	private final OrgUnitService orgUnitService;
	private final OrgUnitMemberService orgUnitMemberService;

	@GetMapping
	public ApiResponse<List<OrgUnitResponse>> list(@PathVariable UUID tenantId) {
		return ApiResponse.ok(orgUnitService.listTree(tenantId));
	}

	@PostMapping
	public ApiResponse<OrgUnitResponse> create(@PathVariable UUID tenantId,
			@Valid @RequestBody OrgUnitCreateRequest request) {
		return ApiResponse.ok(orgUnitService.create(tenantId, request));
	}

	@PutMapping("/{id}")
	public ApiResponse<OrgUnitResponse> update(@PathVariable UUID tenantId, @PathVariable UUID id,
			@RequestBody OrgUnitUpdateRequest request) {
		return ApiResponse.ok(orgUnitService.update(tenantId, id, request));
	}

	@DeleteMapping("/{id}")
	public ApiResponse<OrgUnitResponse> delete(@PathVariable UUID tenantId, @PathVariable UUID id) {
		return ApiResponse.ok(orgUnitService.softDelete(tenantId, id));
	}

	/** 重新启用已停用的部门；上级仍停用时返回 400。 */
	@PostMapping("/{id}/enable")
	public ApiResponse<OrgUnitResponse> enable(@PathVariable UUID tenantId, @PathVariable UUID id) {
		return ApiResponse.ok(orgUnitService.enable(tenantId, id));
	}

	/** 把用户加入部门（幂等）；用户须已是该租户成员，部门须为启用状态。 */
	@PutMapping("/{id}/members/{userId}")
	public ApiResponse<Void> addMember(@PathVariable UUID tenantId, @PathVariable UUID id,
			@PathVariable UUID userId) {
		orgUnitMemberService.addMember(tenantId, id, userId);
		return ApiResponse.ok(null);
	}

	@DeleteMapping("/{id}/members/{userId}")
	public ApiResponse<Void> removeMember(@PathVariable UUID tenantId, @PathVariable UUID id,
			@PathVariable UUID userId) {
		orgUnitMemberService.removeMember(tenantId, id, userId);
		return ApiResponse.ok(null);
	}
}
