package com.iam.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.domain.User;
import com.iam.domain.UserExternalId;
import com.iam.dto.UserExternalIdRequest;
import com.iam.dto.UserExternalIdResponse;
import com.iam.mapper.UserExternalIdMapper;
import com.iam.security.PlatformAdminAuthorization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserExternalIdServiceTest {

	@Mock
	private UserExternalIdMapper userExternalIdMapper;
	@Mock
	private UserAdminService userAdminService;
	@Mock
	private TenantService tenantService;
	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private AdminAuditService adminAuditService;

	private UserExternalIdService service;

	@BeforeEach
	void setUp() {
		service = new UserExternalIdService(
				userExternalIdMapper, userAdminService, tenantService, authorization, adminAuditService);
	}

	@Test
	void list_requiresPlatformAdminAndReturnsMappings() {
		UUID userId = UUID.randomUUID();
		UserExternalId row = row(userId, UUID.randomUUID(), "desk", "emp-1");
		when(userExternalIdMapper.findByUserId(userId)).thenReturn(List.of(row));

		List<UserExternalIdResponse> result = service.list(userId);

		verify(authorization).requirePlatformAdmin();
		assertThat(result).hasSize(1);
		assertThat(result.get(0).getExternalId()).isEqualTo("emp-1");
	}

	@Test
	void findInternal_returnsRowOrThrowsNotFound() {
		UUID tenantId = UUID.randomUUID();
		UserExternalId row = row(UUID.randomUUID(), tenantId, "notes", "notes-100");
		when(userExternalIdMapper.find(tenantId, "notes", "notes-100")).thenReturn(row);

		assertThat(service.findInternal(tenantId, " Notes ", " notes-100 ").getExternalId()).isEqualTo("notes-100");

		when(userExternalIdMapper.find(tenantId, "desk", "missing")).thenReturn(null);
		assertThatThrownBy(() -> service.findInternal(tenantId, "desk", "missing"))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("external id not bound");
	}

	@Test
	void upsertInternal_onlyConfiguredSystem_idempotent_andRejectsForeignBinding() {
		UUID userId = UUID.randomUUID();
		UUID tenantId = UUID.randomUUID();
		UserExternalIdRequest desk = new UserExternalIdRequest();
		desk.setTenantId(tenantId);
		desk.setSystem("other");
		desk.setExternalId("emp-1");
		assertThatThrownBy(() -> service.upsertInternal(userId, desk))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("system must be one of: app-a");

		UserExternalIdRequest allowed = new UserExternalIdRequest();
		allowed.setTenantId(tenantId);
		allowed.setSystem(" APP-A ");
		allowed.setExternalId(" 1001 ");
		UserExternalId same = row(userId, tenantId, "app-a", "1001");
		when(userExternalIdMapper.find(tenantId, "app-a", "1001")).thenReturn(same);
		when(userExternalIdMapper.findByUser(userId, tenantId, "app-a")).thenReturn(same);
		assertThat(service.upsertInternal(userId, allowed).getExternalId()).isEqualTo("1001");
		verify(userExternalIdMapper, never()).insert(any());
		verify(userExternalIdMapper, never()).updateExternalId(any());
		verify(adminAuditService, never()).record(any(), any(UUID.class), any(), any(), any());

		UserExternalId foreign = row(UUID.randomUUID(), tenantId, "app-a", "1001");
		when(userExternalIdMapper.find(tenantId, "app-a", "1001")).thenReturn(foreign);
		assertThatThrownBy(() -> service.upsertInternal(userId, allowed))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("already bound to another user")
				.extracting(ex -> ((BusinessException) ex).getCode())
				.isEqualTo(ErrorCodes.BAD_REQUEST);
	}

	@Test
	void upsertInternal_existingDifferentExternalId_throwsConflict40903WithoutOverwritingAndLogsWarn() {
		UUID userId = UUID.randomUUID();
		UUID tenantId = UUID.randomUUID();
		String sourceIp = "10.0.0.42";
		String expectedHint = "已有映射与回写值不一致，未覆盖；如确属业务系统重建用户，请到管理端手动修改映射";

		User user = new User();
		user.setId(userId);
		user.setEmail("alice@example.com");
		when(userAdminService.requireUser(userId)).thenReturn(user);

		UserExternalId existing = row(userId, tenantId, "app-a", "old-1");
		when(userExternalIdMapper.find(tenantId, "app-a", "new-2")).thenReturn(null);
		when(userExternalIdMapper.findByUser(userId, tenantId, "app-a")).thenReturn(existing);

		UserExternalIdRequest req = new UserExternalIdRequest();
		req.setTenantId(tenantId);
		req.setSystem("app-a");
		req.setExternalId("new-2");

		Logger logger = (Logger) LoggerFactory.getLogger(UserExternalIdService.class);
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		try {
			assertThatThrownBy(() -> service.upsertInternal(userId, req, sourceIp))
					.isInstanceOf(BusinessException.class)
					.hasMessageContaining(expectedHint)
					.satisfies(ex -> {
						BusinessException be = (BusinessException) ex;
						assertThat(be.getCode()).isEqualTo(ErrorCodes.EXTERNAL_ID_MAPPING_CONFLICT);
						assertThat(be.getCode()).isEqualTo(40903);
					});

			verify(userExternalIdMapper, never()).updateExternalId(any());
			verify(userExternalIdMapper, never()).insert(any());
			verify(adminAuditService, never()).record(any(), any(UUID.class), any(), any(), any());

			String warnLog = appender.list.stream()
					.filter(e -> e.getLevel() == Level.WARN)
					.map(ILoggingEvent::getFormattedMessage)
					.reduce("", (a, b) -> a + "\n" + b);
			assertThat(warnLog).contains(
					userId.toString(),
					"alice@example.com",
					tenantId.toString(),
					"system=app-a",
					"from=old-1",
					"to=new-2",
					"sourceIp=" + sourceIp,
					expectedHint);
		} finally {
			logger.detachAppender(appender);
		}
	}

	@Test
	void upsertInternal_insertsNewMapping_withAudit() {
		UUID userId = UUID.randomUUID();
		UUID tenantId = UUID.randomUUID();
		UserExternalIdRequest request = new UserExternalIdRequest();
		request.setTenantId(tenantId);
		request.setSystem("app-a");
		request.setExternalId("2002");
		UserExternalId created = row(userId, tenantId, "app-a", "2002");
		when(userExternalIdMapper.find(tenantId, "app-a", "2002")).thenReturn(null);
		when(userExternalIdMapper.findByUser(userId, tenantId, "app-a")).thenReturn(null, created);

		assertThat(service.upsertInternal(userId, request).getExternalId()).isEqualTo("2002");
		verify(userExternalIdMapper).insert(any());
		verify(adminAuditService).record(eq("user_external_ids"), eq(userId), eq(AdminAuditService.CREATE), any(), any());
	}

	@Test
	void upsert_rejectsUnsupportedSystem() {
		UUID userId = UUID.randomUUID();
		UUID tenantId = UUID.randomUUID();
		UserExternalIdRequest req = new UserExternalIdRequest();
		req.setTenantId(tenantId);
		req.setSystem("other");
		req.setExternalId("h-1");

		assertThatThrownBy(() -> service.upsert(userId, req))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("system must be one of: app-a");
	}

	@Test
	void upsert_insertsNewMappingAndRejectsConflict() {
		UUID userId = UUID.randomUUID();
		UUID tenantId = UUID.randomUUID();
		UserExternalIdRequest req = new UserExternalIdRequest();
		req.setTenantId(tenantId);
		req.setSystem("app-a");
		req.setExternalId("emp-9");

		UserExternalId created = row(userId, tenantId, "app-a", "emp-9");
		when(userExternalIdMapper.findByUser(userId, tenantId, "app-a")).thenReturn(null, created);
		when(userExternalIdMapper.find(tenantId, "app-a", "emp-9")).thenReturn(null);

		UserExternalIdResponse resp = service.upsert(userId, req);
		assertThat(resp.getExternalId()).isEqualTo("emp-9");
		verify(userExternalIdMapper).insert(any(UserExternalId.class));
		verify(adminAuditService).record(eq("user_external_ids"), eq(userId), eq(AdminAuditService.CREATE), eq(null), any());

		// 冲突：该 externalId 已绑给别人
		when(userExternalIdMapper.findByUser(userId, tenantId, "app-a")).thenReturn(null);
		when(userExternalIdMapper.find(tenantId, "app-a", "emp-9")).thenReturn(created);
		assertThatThrownBy(() -> service.upsert(userId, req))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("external id already bound");
	}

	@Test
	void upsert_updatesExistingMappingAndDeleteRecordsAudit() {
		UUID userId = UUID.randomUUID();
		UUID tenantId = UUID.randomUUID();
		UserExternalId existing = row(userId, tenantId, "app-a", "old-id");
		UserExternalId updated = row(userId, tenantId, "app-a", "new-id");
		when(userExternalIdMapper.findByUser(userId, tenantId, "app-a")).thenReturn(existing, updated);

		UserExternalIdRequest req = new UserExternalIdRequest();
		req.setTenantId(tenantId);
		req.setSystem("app-a");
		req.setExternalId("new-id");

		assertThat(service.upsert(userId, req).getExternalId()).isEqualTo("new-id");
		verify(userExternalIdMapper).updateExternalId(any());

		when(userExternalIdMapper.findByUser(userId, tenantId, "app-a")).thenReturn(updated);
		service.delete(userId, tenantId, "app-a");
		verify(userExternalIdMapper).delete(userId, tenantId, "app-a");
	}

	private static UserExternalId row(UUID userId, UUID tenantId, String system, String externalId) {
		UserExternalId r = new UserExternalId();
		r.setUserId(userId);
		r.setTenantId(tenantId);
		r.setSystem(system);
		r.setExternalId(externalId);
		return r;
	}
}
