package com.iam.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iam.domain.AdminAuditLog;
import com.iam.mapper.AdminAuditLogMapper;
import com.iam.mapper.UserMapper;
import com.iam.security.PlatformAdminAuthorization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminAuditServiceTest {

	@Mock
	private AdminAuditLogMapper adminAuditLogMapper;
	@Mock
	private UserMapper userMapper;
	@Mock
	private PlatformAdminAuthorization authorization;

	private AdminAuditService adminAuditService;

	@BeforeEach
	void setUp() {
		adminAuditService = new AdminAuditService(adminAuditLogMapper, userMapper, new ObjectMapper(), authorization,
				new AuditWriteIsolation(TransactionOperations.withoutTransaction()));
	}

	@Test
	void diff_keepsOnlyChangedFieldsAsBeforeAfterKv() {
		Map<String, Object> before = AdminAuditService.snapshot("name", "old", "code", "same");
		Map<String, Object> after = AdminAuditService.snapshot("name", "new", "code", "same");

		Map<String, Object> diff = adminAuditService.diff(before, after);

		assertThat(diff).containsOnlyKeys("name");
		assertThat(((Map<?, ?>) diff.get("name")).get("before")).isEqualTo("old");
		assertThat(((Map<?, ?>) diff.get("name")).get("after")).isEqualTo("new");
	}

	@Test
	void count_requiresPlatformAdmin_andUsesSameFilters() {
		when(adminAuditLogMapper.countRecent("roles", "delete", "e2e")).thenReturn(42L);

		assertThat(adminAuditService.count("roles", "delete", "e2e")).isEqualTo(42L);
		verify(authorization).requirePlatformAdmin();
	}

	@Test
	void record_writesCreateWithAfterSnapshot() {
		when(adminAuditLogMapper.insert(org.mockito.ArgumentMatchers.any())).thenReturn(1);
		UUID roleId = UUID.randomUUID();

		adminAuditService.record("user_roles", roleId, AdminAuditService.CREATE, null,
				AdminAuditService.snapshot("roleCode", "user", "username", "张三"));

		ArgumentCaptor<AdminAuditLog> captor = ArgumentCaptor.forClass(AdminAuditLog.class);
		verify(adminAuditLogMapper).insert(captor.capture());
		AdminAuditLog row = captor.getValue();
		assertThat(row.getTargetTable()).isEqualTo("user_roles");
		assertThat(row.getAction()).isEqualTo("create");
		assertThat(row.getAfterSnapshot()).contains("user");
		assertThat(row.getDiff()).contains("roleCode");
	}

	@Test
	void list_requiresPlatformAdmin() {
		when(adminAuditLogMapper.findRecent(null, null, null, 200, 0)).thenReturn(List.of());

		assertThat(adminAuditService.list(null, null, null, 200, 0)).isEmpty();
		verify(authorization).requirePlatformAdmin();
	}

	/**
	 * 复现：审计 INSERT 失败（如 target_table_id 超过 VARCHAR(64)）。修复前 INSERT 直接跑在业务事务里、异常被吞，
	 * PostgreSQL 事务已 aborted，业务在提交时被静默回滚。修复后 INSERT 必须在 savepoint 内执行且失败只回滚 savepoint。
	 */
	@Test
	void record_insertFailure_isConfinedToSavepoint_andNotRethrown() {
		RecordingSavepoint savepoint = new RecordingSavepoint();
		AdminAuditService service = new AdminAuditService(adminAuditLogMapper, userMapper, new ObjectMapper(),
				authorization, new AuditWriteIsolation(savepoint));
		String tooLongTargetId = UUID.randomUUID() + ":" + UUID.randomUUID();
		when(adminAuditLogMapper.insert(org.mockito.ArgumentMatchers.any())).thenAnswer(invocation -> {
			assertThat(savepoint.inside).as("audit INSERT must run inside the savepoint").isTrue();
			throw new DataIntegrityViolationException("ERROR: value too long for type character varying(64)");
		});

		assertThatCode(() -> service.record("user_org_memberships", tooLongTargetId, AdminAuditService.CREATE, null,
				AdminAuditService.snapshot("tenantId", UUID.randomUUID()))).doesNotThrowAnyException();

		assertThat(savepoint.rolledBack).isEqualTo(1);
		assertThat(savepoint.committed).isZero();
	}

	@Test
	void record_success_runsInsideSavepoint() {
		RecordingSavepoint savepoint = new RecordingSavepoint();
		AdminAuditService service = new AdminAuditService(adminAuditLogMapper, userMapper, new ObjectMapper(),
				authorization, new AuditWriteIsolation(savepoint));
		when(adminAuditLogMapper.insert(org.mockito.ArgumentMatchers.any())).thenAnswer(invocation -> {
			assertThat(savepoint.inside).isTrue();
			return 1;
		});

		service.record("org_units", UUID.randomUUID(), AdminAuditService.CREATE, null, AdminAuditService.snapshot("code", "x"));

		assertThat(savepoint.committed).isEqualTo(1);
		assertThat(savepoint.rolledBack).isZero();
	}

	/** 模拟 savepoint：记录回调是否在“事务”内执行、提交/回滚次数。 */
	static final class RecordingSavepoint implements TransactionOperations {
		boolean inside;
		int committed;
		int rolledBack;

		@Override
		public <T> T execute(TransactionCallback<T> action) {
			inside = true;
			try {
				T result = action.doInTransaction(new SimpleTransactionStatus());
				committed++;
				return result;
			}
			catch (RuntimeException ex) {
				rolledBack++;
				throw ex;
			}
			finally {
				inside = false;
			}
		}
	}
}
