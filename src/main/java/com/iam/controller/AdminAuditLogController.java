package com.iam.controller;

import com.iam.common.PagedApiResponse;
import com.iam.dto.AdminAuditLogResponse;
import com.iam.security.RequirePlatformAdmin;
import com.iam.service.AdminAuditService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin-audit-logs")
@RequirePlatformAdmin
@RequiredArgsConstructor
public class AdminAuditLogController {

	private final AdminAuditService adminAuditService;

	/**
	 * data 仍是当前页数组（与旧版一致）；新增同级字段 {@code total} = 满足筛选条件的总条数。
	 */
	@GetMapping
	public PagedApiResponse<List<AdminAuditLogResponse>> list(
			@RequestParam(required = false) String targetTable,
			@RequestParam(required = false) String action,
			@RequestParam(required = false) String username,
			@RequestParam(defaultValue = "200") int limit,
			@RequestParam(defaultValue = "0") int offset) {
		return PagedApiResponse.ok(adminAuditService.list(targetTable, action, username, limit, offset),
				adminAuditService.count(targetTable, action, username));
	}
}
