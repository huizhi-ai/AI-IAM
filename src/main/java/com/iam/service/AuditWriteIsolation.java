package com.iam.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 审计写入的事务隔离：在当前业务事务里开一个 savepoint（PROPAGATION_NESTED；没有外层事务时开新事务）执行写入。
 * <p>
 * PostgreSQL 里任何一条语句失败都会把整个事务标成 aborted，之后的语句和 COMMIT 都会被拒绝/变成回滚。
 * 如果审计 INSERT 直接跑在业务事务里、失败后只被 catch 掉，业务改动会在提交时被静默回滚，接口却照样返回 200。
 * 放进 savepoint 后，失败只回滚到 savepoint，业务事务保持可用并正常提交；异常照常抛给调用方记录。
 */
@Component
public class AuditWriteIsolation {

	private final TransactionOperations savepoint;

	@Autowired
	public AuditWriteIsolation(PlatformTransactionManager transactionManager) {
		this(nestedTemplate(transactionManager));
	}

	AuditWriteIsolation(TransactionOperations savepoint) {
		this.savepoint = savepoint;
	}

	/** 在 savepoint 里执行写入；失败时已回滚到 savepoint，再把原异常抛出。 */
	public void run(Runnable write) {
		savepoint.executeWithoutResult(status -> write.run());
	}

	static TransactionTemplate nestedTemplate(PlatformTransactionManager transactionManager) {
		TransactionTemplate template = new TransactionTemplate(transactionManager);
		template.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
		template.setName("audit-write");
		return template;
	}
}
