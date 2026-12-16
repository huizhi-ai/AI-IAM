package com.iam.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iam.common.RequestMeta;
import com.iam.domain.AdminAuditLog;
import com.iam.domain.User;
import com.iam.dto.AdminAuditLogResponse;
import com.iam.mapper.AdminAuditLogMapper;
import com.iam.mapper.UserMapper;
import com.iam.security.AuthContext;
import com.iam.security.PlatformAdminAuthorization;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 管理面 CUD 审计：谁改了哪张表、改前/改后/字段 diff。尽力而为：写失败不阻断业务，
 * 但写入在 savepoint 里执行（{@link AuditWriteIsolation}），失败不会让业务事务被静默回滚；失败打 ERROR 日志并带上丢失的 diff。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminAuditService {

	public static final String CREATE = "create";
	public static final String UPDATE = "update";
	public static final String DELETE = "delete";

	private static final int MAX_LIMIT = 500;

	private final AdminAuditLogMapper adminAuditLogMapper;
	private final UserMapper userMapper;
	private final ObjectMapper objectMapper;
	private final PlatformAdminAuthorization authorization;
	private final AuditWriteIsolation auditWriteIsolation;

	public static Map<String, Object> snapshot(Object... kv) {
		if (kv.length % 2 != 0) {
			throw new IllegalArgumentException("snapshot kv must come in pairs");
		}
		Map<String, Object> map = new LinkedHashMap<>();
		for (int i = 0; i < kv.length; i += 2) {
			map.put(String.valueOf(kv[i]), kv[i + 1]);
		}
		return map;
	}

	public void record(String targetTable, UUID targetTableId, String action,
			Map<String, Object> before, Map<String, Object> after) {
		record(targetTable, targetTableId == null ? null : targetTableId.toString(), action, before, after);
	}

	public void record(String targetTable, String targetTableId, String action,
			Map<String, Object> before, Map<String, Object> after) {
		if (!CREATE.equals(action) && !UPDATE.equals(action) && !DELETE.equals(action)) {
			log.warn("admin audit skipped invalid action={}", action);
			return;
		}
		Map<String, Object> diff = diff(before, after);
		if (UPDATE.equals(action) && diff.isEmpty()) {
			return;
		}
		UUID actorId = AuthContext.getUserId();
		AdminAuditLog row = new AdminAuditLog();
		row.setUserId(actorId);
		row.setTargetTable(targetTable);
		row.setTargetTableId(targetTableId);
		row.setAction(action);
		row.setIp(RequestMeta.ip());
		try {
			row.setBeforeSnapshot(toJson(before));
			row.setAfterSnapshot(toJson(after));
			row.setDiff(toJson(diff));
			// 查用户名和 INSERT 都放进 savepoint：任何一条失败只回滚审计，不会让 PostgreSQL 把业务事务标成 aborted
			auditWriteIsolation.run(() -> {
				row.setUsername(resolveUsername(actorId));
				adminAuditLogMapper.insert(row);
			});
		}
		catch (RuntimeException ex) {
			log.error("admin audit insert failed, business change kept but audit row lost: op=audit.{} step=insert operator={} username={} tenantId={} table={} targetId={} ip={} diff={} reason={}",
					action, actorId, row.getUsername(), tenantOf(before, after), targetTable, targetTableId, row.getIp(),
					row.getDiff(), NestedExceptionUtils.getMostSpecificCause(ex).getMessage(), ex);
		}
	}

	private static Object tenantOf(Map<String, Object> before, Map<String, Object> after) {
		if (after != null && after.get("tenantId") != null) {
			return after.get("tenantId");
		}
		if (before != null && before.get("tenantId") != null) {
			return before.get("tenantId");
		}
		return AuthContext.getTenantId();
	}

	public List<AdminAuditLogResponse> list(String targetTable, String action, String username, int limit, int offset) {
		authorization.requirePlatformAdmin();
		int safeLimit = Math.min(Math.max(limit, 1), MAX_LIMIT);
		int safeOffset = Math.max(offset, 0);
		return adminAuditLogMapper.findRecent(targetTable, action, username, safeLimit, safeOffset).stream()
				.map(this::toResponse)
				.toList();
	}

	/** 与 {@link #list} 相同筛选条件下的总条数，供分页显示 total。 */
	public long count(String targetTable, String action, String username) {
		authorization.requirePlatformAdmin();
		return adminAuditLogMapper.countRecent(targetTable, action, username);
	}

	Map<String, Object> diff(Map<String, Object> before, Map<String, Object> after) {
		Set<String> keys = new LinkedHashSet<>();
		if (before != null) {
			keys.addAll(before.keySet());
		}
		if (after != null) {
			keys.addAll(after.keySet());
		}
		Map<String, Object> diff = new LinkedHashMap<>();
		for (String key : keys) {
			Object left = before == null ? null : before.get(key);
			Object right = after == null ? null : after.get(key);
			if (Objects.equals(normalize(left), normalize(right))) {
				continue;
			}
			Map<String, Object> change = new LinkedHashMap<>();
			change.put("before", left);
			change.put("after", right);
			diff.put(key, change);
		}
		return diff;
	}

	private AdminAuditLogResponse toResponse(AdminAuditLog row) {
		AdminAuditLogResponse response = new AdminAuditLogResponse();
		response.setId(row.getId());
		response.setUsername(row.getUsername());
		response.setUserId(row.getUserId());
		response.setTargetTable(row.getTargetTable());
		response.setTargetTableId(row.getTargetTableId());
		response.setAction(row.getAction());
		response.setIp(row.getIp());
		response.setBeforeSnapshot(fromJson(row.getBeforeSnapshot()));
		response.setAfterSnapshot(fromJson(row.getAfterSnapshot()));
		response.setDiff(fromJson(row.getDiff()));
		response.setCreatedAt(row.getCreatedAt());
		return response;
	}

	private String resolveUsername(UUID actorId) {
		if (actorId == null) {
			return null;
		}
		User user = userMapper.findById(actorId);
		if (user == null) {
			return actorId.toString();
		}
		if (StringUtils.hasText(user.getUsername())) {
			return user.getUsername();
		}
		if (StringUtils.hasText(user.getEmail())) {
			return user.getEmail();
		}
		return user.getDisplayName();
	}

	private Object normalize(Object value) {
		if (value instanceof Object[] array) {
			return Arrays.asList(array);
		}
		return value;
	}

	private String toJson(Object value) {
		if (value == null) {
			return null;
		}
		try {
			return objectMapper.writeValueAsString(value);
		}
		catch (JsonProcessingException ex) {
			throw new IllegalStateException("audit json serialize failed", ex);
		}
	}

	private Object fromJson(String json) {
		if (!StringUtils.hasText(json)) {
			return null;
		}
		try {
			return objectMapper.readValue(json, Object.class);
		}
		catch (JsonProcessingException ex) {
			return json;
		}
	}

	public static List<String> sortedCopy(List<String> values) {
		if (values == null) {
			return List.of();
		}
		List<String> copy = new ArrayList<>(values);
		copy.sort(String::compareTo);
		return copy;
	}
}
