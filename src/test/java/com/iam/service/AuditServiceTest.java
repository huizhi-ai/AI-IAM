package com.iam.service;

import com.iam.domain.AuditEvent;
import com.iam.mapper.AuditEventMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionOperations;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AuditServiceTest {

	@Mock
	private AuditEventMapper auditEventMapper;

	private AuditService auditService;

	@BeforeEach
	void setUp() {
		auditService = new AuditService(auditEventMapper, new AuditWriteIsolation(TransactionOperations.withoutTransaction()));
	}

	@Test
	void record_insertsAuditEvent() {
		UUID tenantId = UUID.randomUUID();
		UUID userId = UUID.randomUUID();

		auditService.record(AuditService.LOGIN_SUCCESS, tenantId, userId, true, "{\"ip\":\"127.0.0.1\"}");

		ArgumentCaptor<AuditEvent> captor = ArgumentCaptor.forClass(AuditEvent.class);
		verify(auditEventMapper).insert(captor.capture());
		assertThat(captor.getValue().getEventType()).isEqualTo(AuditService.LOGIN_SUCCESS);
		assertThat(captor.getValue().getTenantId()).isEqualTo(tenantId);
		assertThat(captor.getValue().getActorUserId()).isEqualTo(userId);
		assertThat(captor.getValue().getSuccess()).isTrue();
	}

	@Test
	void record_swallowsDatabaseExceptionWithoutBreakingMainFlow() {
		doThrow(new RuntimeException("db error")).when(auditEventMapper).insert(any());

		assertThatCode(() -> auditService.record(AuditService.LOGIN_FAILURE, null, null, false, null))
				.doesNotThrowAnyException();
	}

	@Test
	void record_insertFailure_isConfinedToSavepoint() {
		AdminAuditServiceTest.RecordingSavepoint savepoint = new AdminAuditServiceTest.RecordingSavepoint();
		AuditService service = new AuditService(auditEventMapper, new AuditWriteIsolation(savepoint));
		doThrow(new DataIntegrityViolationException("ERROR: value too long for type character varying(64)"))
				.when(auditEventMapper).insert(any());

		assertThatCode(() -> service.record(AuditService.PROFILE_UPDATED, null, UUID.randomUUID(), true, null))
				.doesNotThrowAnyException();
		assertThat(savepoint.rolledBack).isEqualTo(1);
	}
}
