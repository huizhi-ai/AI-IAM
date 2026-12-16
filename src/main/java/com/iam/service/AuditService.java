package com.iam.service;

import com.iam.common.RequestMeta;
import com.iam.domain.AuditEvent;
import com.iam.mapper.AuditEventMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * 认证/授权事件落 audit_events，供网关对账。审计是尽力而为：写失败不阻断主流程，
 * 但写入放在 savepoint 里（{@link AuditWriteIsolation}），失败不会把业务事务一起拖成回滚；失败打 ERROR 日志。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

	public static final String LOGIN_SUCCESS = "LOGIN_SUCCESS";
	public static final String LOGIN_FAILURE = "LOGIN_FAILURE";
	public static final String SSO_SUCCESS = "SSO_SUCCESS";
	public static final String SSO_FAILURE = "SSO_FAILURE";
	/** 首登按邮箱把外部身份（如纷享 openUserId）绑定到已有用户。 */
	public static final String SSO_IDENTITY_LINKED = "SSO_IDENTITY_LINKED";
	public static final String TOKEN_ISSUED = "TOKEN_ISSUED";
	public static final String TOKEN_REVOKED = "TOKEN_REVOKED";
	public static final String TOKEN_EXCHANGED = "TOKEN_EXCHANGED";
	public static final String TOKEN_REUSE_DETECTED = "TOKEN_REUSE_DETECTED";
	public static final String PASSWORD_RESET = "PASSWORD_RESET";
	public static final String USER_ACTIVATED = "USER_ACTIVATED";
	public static final String USER_STATUS_CHANGED = "USER_STATUS_CHANGED";
	public static final String AGENT_CREATED = "AGENT_CREATED";
	public static final String AGENT_UPDATED = "AGENT_UPDATED";
	public static final String AGENT_STATUS_CHANGED = "AGENT_STATUS_CHANGED";
	public static final String AGENT_DELETED = "AGENT_DELETED";
	public static final String AGENT_KEY_CREATED = "AGENT_KEY_CREATED";
	public static final String AGENT_KEY_REVOKED = "AGENT_KEY_REVOKED";
	public static final String PROFILE_UPDATED = "PROFILE_UPDATED";
	/** 测试用物理删除用户（actor = 操作人，detail 里有被删用户 id / 邮箱）。 */
	public static final String USER_HARD_DELETED = "USER_HARD_DELETED";

	private final AuditEventMapper auditEventMapper;
	private final AuditWriteIsolation auditWriteIsolation;

	public void record(String eventType, UUID tenantId, UUID actorUserId, boolean success, String detailJson) {
		AuditEvent event = new AuditEvent();
		event.setEventType(eventType);
		event.setTenantId(tenantId);
		event.setActorUserId(actorUserId);
		event.setSuccess(success);
		event.setIpAddress(RequestMeta.ip());
		event.setUserAgent(RequestMeta.userAgent());
		event.setDetail(detailJson);
		try {
			auditWriteIsolation.run(() -> auditEventMapper.insert(event));
		}
		catch (RuntimeException ex) {
			log.error("audit event insert failed, business change kept but audit row lost: op=audit.event step=insert eventType={} operator={} tenantId={} success={} ip={} userAgent={} detail={} reason={}",
					eventType, actorUserId, tenantId, success, event.getIpAddress(), event.getUserAgent(), detailJson,
					NestedExceptionUtils.getMostSpecificCause(ex).getMessage(), ex);
		}
	}
}
