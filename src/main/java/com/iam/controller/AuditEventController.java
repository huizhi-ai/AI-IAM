package com.iam.controller;

import com.iam.common.PagedApiResponse;
import com.iam.dto.AuditEventResponse;
import com.iam.mapper.AuditEventMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.RequirePlatformAdmin;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** 安全认证与凭证事件流水（LOGIN_FAILURE / TOKEN_EXCHANGED / TOKEN_REUSE_DETECTED / AGENT_KEY_* 等）。 */
@RestController
@RequestMapping("/api/v1/audit-events")
@RequirePlatformAdmin
@RequiredArgsConstructor
public class AuditEventController {

	private static final int MAX_LIMIT = 500;

	private final AuditEventMapper auditEventMapper;
	private final PlatformAdminAuthorization authorization;

	@GetMapping
	public PagedApiResponse<List<AuditEventResponse>> list(
			@RequestParam(required = false) UUID tenantId,
			@RequestParam(required = false) String eventType,
			@RequestParam(required = false) Boolean success,
			@RequestParam(defaultValue = "50") int limit,
			@RequestParam(defaultValue = "0") int offset) {
		authorization.requirePlatformAdmin();
		int boundedLimit = Math.max(1, Math.min(limit, MAX_LIMIT));
		int boundedOffset = Math.max(0, offset);
		String normalizedType = StringUtils.hasText(eventType) ? eventType.trim() : null;
		List<AuditEventResponse> rows = auditEventMapper.findRecent(
				tenantId, normalizedType, success, boundedLimit, boundedOffset);
		long total = auditEventMapper.countRecent(tenantId, normalizedType, success);
		return PagedApiResponse.ok(rows, total);
	}
}
