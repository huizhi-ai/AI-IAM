package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.DingTalkOrgDepartmentResponse;
import com.iam.dto.DingTalkOrgSyncRunResponse;
import com.iam.dto.DingTalkOrgUserResponse;
import com.iam.dto.PageResponse;
import com.iam.security.RequirePlatformAdmin;
import com.iam.service.DingTalkOrgQueryService;
import com.iam.service.DingTalkOrgSyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

/**
 * 钉钉组织镜像查询与同步。查询只读本地库；同步由定时任务或手动触发，避免频繁打钉钉。
 */
@RestController
@RequestMapping("/api/v1/dingtalk/org")
@RequirePlatformAdmin
@RequiredArgsConstructor
public class DingTalkOrgController {

	private final DingTalkOrgQueryService queryService;
	private final DingTalkOrgSyncService syncService;

	// ---------- users ----------

	@GetMapping("/users/by-mobile")
	public ApiResponse<DingTalkOrgUserResponse> byMobile(@RequestParam String mobile) {
		return ApiResponse.ok(queryService.requireByMobile(mobile));
	}

	@GetMapping("/users/by-email")
	public ApiResponse<DingTalkOrgUserResponse> byEmail(@RequestParam String email) {
		return ApiResponse.ok(queryService.requireByEmail(email));
	}

	@GetMapping("/users/by-org-email")
	public ApiResponse<DingTalkOrgUserResponse> byOrgEmail(@RequestParam String orgEmail) {
		return ApiResponse.ok(queryService.requireByOrgEmail(orgEmail));
	}

	@GetMapping("/users/by-userid")
	public ApiResponse<DingTalkOrgUserResponse> byUserid(@RequestParam String userid) {
		return ApiResponse.ok(queryService.requireByUserid(userid));
	}

	@GetMapping("/users/by-union-id")
	public ApiResponse<DingTalkOrgUserResponse> byUnionId(@RequestParam String unionId) {
		return ApiResponse.ok(queryService.requireByUnionId(unionId));
	}

	@GetMapping("/users/by-job-number")
	public ApiResponse<List<DingTalkOrgUserResponse>> byJobNumber(@RequestParam String jobNumber) {
		return ApiResponse.ok(queryService.listByJobNumber(jobNumber));
	}

	@GetMapping("/users/by-mobiles")
	public ApiResponse<List<DingTalkOrgUserResponse>> byMobiles(@RequestParam String mobiles) {
		return ApiResponse.ok(queryService.listByMobiles(splitCsv(mobiles)));
	}

	@GetMapping("/users/by-emails")
	public ApiResponse<List<DingTalkOrgUserResponse>> byEmails(@RequestParam String emails) {
		return ApiResponse.ok(queryService.listByEmails(splitCsv(emails)));
	}

	@GetMapping("/users")
	public ApiResponse<PageResponse<DingTalkOrgUserResponse>> searchUsers(
			@RequestParam(required = false) String keyword,
			@RequestParam(required = false) String status,
			@RequestParam(defaultValue = "1") int page,
			@RequestParam(defaultValue = "20") int size) {
		return ApiResponse.ok(queryService.searchUsers(keyword, status, page, size));
	}

	@GetMapping("/departments/{deptId}/users")
	public ApiResponse<List<DingTalkOrgUserResponse>> usersByDept(
			@PathVariable Long deptId,
			@RequestParam(required = false) String status) {
		return ApiResponse.ok(queryService.listUsersByDeptId(deptId, status));
	}

	// ---------- departments ----------

	@GetMapping("/departments/{deptId}")
	public ApiResponse<DingTalkOrgDepartmentResponse> getDepartment(@PathVariable Long deptId) {
		return ApiResponse.ok(queryService.requireDepartment(deptId));
	}

	@GetMapping("/departments")
	public ApiResponse<List<DingTalkOrgDepartmentResponse>> listDepartments(
			@RequestParam(required = false) Long parentDeptId,
			@RequestParam(required = false) String status,
			@RequestParam(required = false) String keyword) {
		return ApiResponse.ok(queryService.listDepartments(parentDeptId, status, keyword));
	}

	@GetMapping("/departments/{deptId}/children")
	public ApiResponse<List<DingTalkOrgDepartmentResponse>> children(
			@PathVariable Long deptId,
			@RequestParam(required = false) String status) {
		return ApiResponse.ok(queryService.listChildren(deptId, status));
	}

	@GetMapping("/departments/by-ids")
	public ApiResponse<List<DingTalkOrgDepartmentResponse>> departmentsByIds(@RequestParam String ids) {
		List<Long> deptIds = splitCsv(ids).stream()
				.filter(s -> !s.isBlank())
				.map(Long::valueOf)
				.toList();
		return ApiResponse.ok(queryService.listDepartmentsByIds(deptIds));
	}

	// ---------- sync ----------

	@PostMapping("/sync")
	public ApiResponse<DingTalkOrgSyncRunResponse> syncNow() {
		return ApiResponse.ok(syncService.syncManual());
	}

	@GetMapping("/sync/latest")
	public ApiResponse<DingTalkOrgSyncRunResponse> latestSync() {
		return ApiResponse.ok(syncService.latestRun());
	}

	private static List<String> splitCsv(String raw) {
		if (raw == null || raw.isBlank()) {
			return List.of();
		}
		return Arrays.stream(raw.split(","))
				.map(String::trim)
				.filter(s -> !s.isEmpty())
				.toList();
	}
}
