package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.security.AuthContext;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.UUID;

/**
 * 管理台写操作被业务规则拒绝时的统一出口：先打一条带完整上下文的 warn 日志
 * （谁、哪个租户、什么操作、哪一步、为什么），再返回给前端可直接展示的中文原因。
 */
@Slf4j
final class AdminRefusals {

	/** 列举引用方时最多展示的名字个数。 */
	static final int SAMPLE_LIMIT = 5;

	private AdminRefusals() {
	}

	static BusinessException refuse(int errorCode, String op, String step, UUID tenantId, String target,
			String reason) {
		log.warn("admin operation refused: op={} step={} operator={} tenantId={} target={} reason={}",
				op, step, AuthContext.getUserId(), tenantId, target, reason);
		return BusinessException.badRequest(errorCode, reason);
	}

	/** 把「部分名字 + 总数」拼成「a、b、c 等」或「a、b」。 */
	static String sample(List<String> names, long total) {
		String joined = String.join("、", names);
		return total > names.size() ? joined + " 等" : joined;
	}
}
