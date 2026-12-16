package com.iam.service;

import com.iam.mapper.RefreshTokenMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * 检测到 Refresh Token 重放或并发竞争时，使用独立 REQUIRES_NEW 事务提交全族吊销与安全审计，
 * 避免外层抛出 401 异常导致整族吊销被 Spring 事务回滚。
 */
@Slf4j
@Component
public class RefreshTokenFamilyRevoker {

	private final RefreshTokenMapper refreshTokenMapper;
	private final AuditService auditService;
	private final TransactionTemplate requiresNewTx;

	public RefreshTokenFamilyRevoker(RefreshTokenMapper refreshTokenMapper, AuditService auditService) {
		this(refreshTokenMapper, auditService, null);
	}

	@Autowired
	public RefreshTokenFamilyRevoker(
			RefreshTokenMapper refreshTokenMapper,
			AuditService auditService,
			@Autowired(required = false) PlatformTransactionManager transactionManager) {
		this.refreshTokenMapper = refreshTokenMapper;
		this.auditService = auditService;
		if (transactionManager != null) {
			TransactionTemplate tpl = new TransactionTemplate(transactionManager);
			tpl.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
			this.requiresNewTx = tpl;
		}
		else {
			this.requiresNewTx = null;
		}
	}

	public void revokeFamilyOnReuse(UUID familyId, UUID tenantId, UUID userId, UUID tokenId) {
		if (familyId == null) {
			return;
		}
		Runnable work = () -> {
			int revoked = refreshTokenMapper.revokeByFamilyId(familyId);
			log.warn("Refresh token reuse detected: familyId={} tokenId={} userId={} tenantId={} revokedInFamily={}",
					familyId, tokenId, userId, tenantId, revoked);
			if (auditService != null) {
				auditService.record(AuditService.TOKEN_REUSE_DETECTED, tenantId, userId, false,
						"{\"familyId\":\"" + familyId + "\",\"tokenId\":\"" + tokenId + "\"}");
			}
		};
		if (requiresNewTx != null) {
			requiresNewTx.executeWithoutResult(status -> work.run());
		}
		else {
			work.run();
		}
	}
}
