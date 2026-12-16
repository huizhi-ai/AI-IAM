package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.domain.DingTalkOrgImportBatch;
import com.iam.domain.DingTalkOrgImportPendingChange;
import com.iam.domain.DingTalkOrgImportUnit;
import com.iam.dto.DingTalkOrgChangeActionRequest;
import com.iam.dto.DingTalkOrgImportRequest;
import com.iam.dto.DingTalkOrgImportResultResponse;
import com.iam.dto.DingTalkOrgSyncRunResponse;
import com.iam.dto.DingTalkOrgSyncStatusResponse;
import com.iam.dto.DingTalkOrgSyncTriggerResponse;
import com.iam.dto.DingTalkOrgTreeResponse;
import com.iam.dto.PageResponse;
import com.iam.security.RequirePlatformAdmin;
import com.iam.service.DingTalkOrgImportChangeDetector;
import com.iam.service.DingTalkOrgImportService;
import com.iam.service.DingTalkOrgSyncAdminService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 管理台「租户与组织 → 钉钉组织架构同步」页面接口（仅平台管理员）。
 * 全部是新增接口；原有 /api/v1/dingtalk/org/** 不变。只有「手动触发」会调用钉钉，其余只读写本地库。
 */
@RestController
@RequestMapping("/api/v1/dingtalk/org-sync-admin")
@RequirePlatformAdmin
@RequiredArgsConstructor
public class DingTalkOrgSyncAdminController {

	private final DingTalkOrgSyncAdminService syncAdminService;
	private final DingTalkOrgImportService importService;

	// ---------- 定时任务 / 同步记录 ----------

	@GetMapping("/status")
	public ApiResponse<DingTalkOrgSyncStatusResponse> status() {
		return ApiResponse.ok(syncAdminService.status());
	}

	@PostMapping("/trigger")
	public ApiResponse<DingTalkOrgSyncTriggerResponse> trigger() {
		return ApiResponse.ok(syncAdminService.trigger());
	}

	@GetMapping("/runs")
	public ApiResponse<PageResponse<DingTalkOrgSyncRunResponse>> runs(
			@RequestParam(required = false) String triggerType,
			@RequestParam(required = false) String status,
			@RequestParam(defaultValue = "1") int page,
			@RequestParam(defaultValue = "20") int size) {
		return ApiResponse.ok(syncAdminService.runs(triggerType, status, page, size));
	}

	@GetMapping("/runs/{id}")
	public ApiResponse<DingTalkOrgSyncRunResponse> run(@PathVariable UUID id) {
		return ApiResponse.ok(syncAdminService.run(id));
	}

	// ---------- 钉钉导入组织架构 ----------

	/** 左侧钉钉组织树（本地快照，不调钉钉）。刷新快照 = 手动触发一次同步。 */
	@GetMapping("/tree")
	public ApiResponse<DingTalkOrgTreeResponse> tree(@RequestParam UUID tenantId) {
		return ApiResponse.ok(importService.tree(tenantId));
	}

	@PostMapping("/import")
	public ApiResponse<DingTalkOrgImportResultResponse> importSelection(@Valid @RequestBody DingTalkOrgImportRequest request) {
		return ApiResponse.ok(importService.importSelection(request));
	}

	@GetMapping("/imports")
	public ApiResponse<PageResponse<DingTalkOrgImportBatch>> imports(
			@RequestParam(required = false) UUID tenantId,
			@RequestParam(defaultValue = "1") int page,
			@RequestParam(defaultValue = "20") int size) {
		return ApiResponse.ok(importService.batches(tenantId, page, size));
	}

	@GetMapping("/imports/{id}")
	public ApiResponse<DingTalkOrgImportBatch> importBatch(@PathVariable UUID id) {
		return ApiResponse.ok(importService.batch(id));
	}

	@GetMapping("/imported-units")
	public ApiResponse<List<DingTalkOrgImportUnit>> importedUnits(@RequestParam(required = false) UUID tenantId) {
		return ApiResponse.ok(importService.importedUnits(tenantId));
	}

	// ---------- 待确认变更（导入部门在钉钉侧的变化） ----------

	@GetMapping("/pending-changes")
	public ApiResponse<PageResponse<DingTalkOrgImportPendingChange>> pendingChanges(
			@RequestParam(required = false) UUID tenantId,
			@RequestParam(defaultValue = "PENDING") String status,
			@RequestParam(defaultValue = "1") int page,
			@RequestParam(defaultValue = "50") int size) {
		return ApiResponse.ok(importService.pendingChanges(tenantId, status, page, size));
	}

	/** 只对比本地镜像重新检测，不调钉钉。 */
	@PostMapping("/pending-changes/detect")
	public ApiResponse<DingTalkOrgImportChangeDetector.DetectResult> detect() {
		return ApiResponse.ok(importService.redetect());
	}

	@PostMapping("/pending-changes/{id}/apply")
	public ApiResponse<DingTalkOrgImportPendingChange> apply(@PathVariable UUID id,
			@RequestBody(required = false) DingTalkOrgChangeActionRequest request) {
		return ApiResponse.ok(importService.applyChange(id, request));
	}

	@PostMapping("/pending-changes/{id}/dismiss")
	public ApiResponse<DingTalkOrgImportPendingChange> dismiss(@PathVariable UUID id,
			@RequestBody(required = false) DingTalkOrgChangeActionRequest request) {
		return ApiResponse.ok(importService.dismissChange(id, request));
	}
}
