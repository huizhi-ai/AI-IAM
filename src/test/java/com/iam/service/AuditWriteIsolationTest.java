package com.iam.service;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 审计写入走 PROPAGATION_NESTED（savepoint）：成功释放 savepoint，失败回滚到 savepoint 并把异常抛回。 */
class AuditWriteIsolationTest {

	private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
	private final TransactionStatus status = mock(TransactionStatus.class);
	private final AuditWriteIsolation isolation = new AuditWriteIsolation(transactionManager);

	@Test
	void run_usesNestedPropagation_andCommitsSavepointOnSuccess() {
		when(transactionManager.getTransaction(any())).thenReturn(status);
		boolean[] ran = {false};

		isolation.run(() -> ran[0] = true);

		ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);
		verify(transactionManager).getTransaction(definition.capture());
		assertThat(definition.getValue().getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_NESTED);
		assertThat(ran[0]).isTrue();
		verify(transactionManager).commit(status);
		verify(transactionManager, never()).rollback(any());
	}

	@Test
	void run_rollsBackToSavepointAndRethrowsOnFailure() {
		when(transactionManager.getTransaction(any())).thenReturn(status);
		DataIntegrityViolationException failure =
				new DataIntegrityViolationException("ERROR: value too long for type character varying(64)");

		assertThatThrownBy(() -> isolation.run(() -> {
			throw failure;
		})).isSameAs(failure);
		verify(transactionManager).rollback(status);
		verify(transactionManager, never()).commit(any());
	}
}
