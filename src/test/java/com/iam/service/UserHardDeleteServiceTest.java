package com.iam.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.IamProperties;
import com.iam.domain.User;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserExternalIdMapper;
import com.iam.mapper.UserHardDeleteMapper;
import com.iam.mapper.UserMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.PrincipalLiveCache;
import com.iam.support.AuthContextTestSupport;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserHardDeleteServiceTest {

	private static final UUID OPERATOR_ID = UUID.fromString("99999999-9999-9999-9999-999999999999");

	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private PrivilegedAccountGuard guard;
	@Mock
	private UserMapper userMapper;
	@Mock
	private RoleMapper roleMapper;
	@Mock
	private TenantMembershipMapper tenantMembershipMapper;
	@Mock
	private UserAppAssignmentMapper userAppAssignmentMapper;
	@Mock
	private UserExternalIdMapper userExternalIdMapper;
	@Mock
	private FederatedIdentityMapper federatedIdentityMapper;
	@Mock
	private UserHardDeleteMapper deleteMapper;
	@Mock
	private AdminAuditService adminAuditService;
	@Mock
	private AuditService auditService;
	@Mock
	private PrincipalLiveCache principalLiveCache;

	private final IamProperties properties = new IamProperties();
	private UserHardDeleteService service;
	private User target;

	@BeforeEach
	void setUp() {
		AuthContextTestSupport.bindUser(OPERATOR_ID, List.of(), TestFixtures.TENANT_ID);
		properties.setUserHardDeleteEnabled(true);
		service = new UserHardDeleteService(properties, authorization, guard, userMapper, roleMapper,
				tenantMembershipMapper, userAppAssignmentMapper, userExternalIdMapper, federatedIdentityMapper,
				deleteMapper, adminAuditService, auditService, principalLiveCache, new ObjectMapper());
		target = TestFixtures.activeUser();
	}

	@AfterEach
	void tearDown() {
		AuthContextTestSupport.clear();
	}

	@Test
	void flagOff_returns404_andTouchesNothing() {
		properties.setUserHardDeleteEnabled(false);

		assertThatThrownBy(() -> service.hardDelete(target.getId(), target.getEmail()))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.NOT_FOUND));
		verifyNoInteractions(deleteMapper, userMapper, adminAuditService);
	}

	@Test
	void nonPlatformAdmin_returns403() {
		when(authorization.isPlatformAdmin()).thenReturn(false);

		assertThatThrownBy(() -> service.hardDelete(target.getId(), target.getEmail()))
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.FORBIDDEN));
		verifyNoInteractions(deleteMapper);
	}

	@Test
	void unknownUser_returns404() {
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(userMapper.findById(target.getId())).thenReturn(null);

		assertThatThrownBy(() -> service.hardDelete(target.getId(), target.getEmail()))
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.NOT_FOUND));
		verifyNoInteractions(deleteMapper);
	}

	@Test
	void confirmEmailMismatch_isRefused() {
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(userMapper.findById(target.getId())).thenReturn(target);

		assertThatThrownBy(() -> service.hardDelete(target.getId(), "other@example.com"))
				.hasMessageContaining("确认邮箱");
		assertThatThrownBy(() -> service.hardDelete(target.getId(), null)).hasMessageContaining("确认邮箱");
		verifyNoInteractions(deleteMapper);
		verify(guard, never()).checkHardDelete(any());
	}

	@Test
	void guardRefusal_stopsBeforeAnyDelete() {
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(userMapper.findById(target.getId())).thenReturn(target);
		doThrow(BusinessException.badRequest(ErrorCodes.SELF_PROTECTION, "不能删除自己的账号"))
				.when(guard).checkHardDelete(target);

		assertThatThrownBy(() -> service.hardDelete(target.getId(), target.getEmail()))
				.hasMessageContaining("不能删除自己");
		verifyNoInteractions(deleteMapper, adminAuditService);
	}

	@Test
	void success_deletesChildRowsBeforeUser_keepsAudit_andRecordsDeletion() {
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(userMapper.findById(target.getId())).thenReturn(target);
		when(tenantMembershipMapper.findByUserId(target.getId()))
				.thenReturn(List.of(TestFixtures.membership(TestFixtures.TENANT_ID, target.getId())));
		when(deleteMapper.deleteUserRoles(target.getId())).thenReturn(3);
		when(deleteMapper.deleteUser(target.getId())).thenReturn(1);

		Map<String, Integer> counts = service.hardDelete(target.getId(), "  USER@example.com ");

		assertThat(counts).containsEntry("users", 1).containsEntry("user_roles", 3)
				.containsKeys("tenant_memberships", "credentials", "federated_identities", "user_external_ids",
						"refresh_tokens", "authorization_codes", "user_org_memberships", "user_app_assignments",
						"admin_audit_logs.actor_cleared", "audit_events.actor_cleared");
		InOrder order = inOrder(guard, deleteMapper, principalLiveCache, adminAuditService);
		order.verify(guard).checkHardDelete(target);
		order.verify(deleteMapper).deleteUserRoles(target.getId());
		order.verify(deleteMapper).deleteTenantMemberships(target.getId());
		order.verify(deleteMapper).clearAdminAuditLogActor(target.getId());
		order.verify(deleteMapper).clearAuditEventActor(target.getId());
		order.verify(deleteMapper).deleteUser(target.getId());
		order.verify(principalLiveCache).invalidateUser(target.getId());
		@SuppressWarnings("unchecked")
		ArgumentCaptor<Map<String, Object>> before = ArgumentCaptor.forClass(Map.class);
		order.verify(adminAuditService).record(eq("users"), eq(target.getId()), eq(AdminAuditService.DELETE),
				before.capture(), anyMap());
		assertThat(before.getValue()).containsEntry("email", TestFixtures.EMAIL)
				.containsEntry("tenantIds", List.of(TestFixtures.TENANT_ID));
		verify(deleteMapper).deleteEmailVerificationCodes(TestFixtures.EMAIL);
		verify(auditService).record(eq(AuditService.USER_HARD_DELETED), eq(TestFixtures.TENANT_ID), eq(OPERATOR_ID),
				eq(true), anyString());
	}

	@Test
	void emailMatches_ignoresCaseAndSpaces_rejectsBlank() {
		assertThat(UserHardDeleteService.emailMatches("A@b.com", " a@B.com ")).isTrue();
		assertThat(UserHardDeleteService.emailMatches("a@b.com", "a@b.co")).isFalse();
		assertThat(UserHardDeleteService.emailMatches(null, "a@b.com")).isFalse();
		assertThat(UserHardDeleteService.emailMatches("a@b.com", " ")).isFalse();
	}
}
