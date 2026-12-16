package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.config.PostgresAdvisoryLock;
import com.iam.domain.User;
import com.iam.domain.UserExternalId;
import com.iam.dto.UserExternalIdRequest;
import com.iam.dto.UserExternalIdResponse;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserExternalIdMapper;
import com.iam.mapper.UserRoleMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.support.AuthContextTestSupport;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserExternalIdSecurityTest {

	@Mock
	private UserExternalIdMapper userExternalIdMapper;
	@Mock
	private UserAdminService userAdminService;
	@Mock
	private TenantService tenantService;
	@Mock
	private TenantMembershipMapper tenantMembershipMapper;
	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private UserRoleMapper userRoleMapper;
	@Mock
	private PostgresAdvisoryLock advisoryLock;
	@Mock
	private AdminAuditService adminAuditService;

	@AfterEach
	void tearDown() {
		AuthContextTestSupport.clear();
	}

	private UserExternalIdService service() {
		PrivilegedAccountGuard guard = new PrivilegedAccountGuard(authorization, userRoleMapper, advisoryLock);
		return new UserExternalIdService(
				userExternalIdMapper, userAdminService, tenantService,
				authorization, adminAuditService, tenantMembershipMapper, guard);
	}

	@Test
	void upsert_rejectsUserNotInTenant() {
		UUID tenantId = TestFixtures.TENANT_ID;
		UUID targetUserId = TestFixtures.USER_ID;
		User user = TestFixtures.activeUser();
		when(tenantService.requireTenant(tenantId)).thenReturn(TestFixtures.tenant());
		when(userAdminService.requireUser(targetUserId)).thenReturn(user);
		when(tenantMembershipMapper.findByTenantIdAndUserId(tenantId, targetUserId)).thenReturn(null);

		UserExternalIdRequest req = new UserExternalIdRequest();
		req.setTenantId(tenantId);
		req.setSystem("notes");
		req.setExternalId("ext-123");

		assertThatThrownBy(() -> service().upsert(targetUserId, req))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("User is not a member of this tenant");
		verifyNoInteractions(userExternalIdMapper);
	}

	@Test
	void upsert_blocksSystemAccount() {
		UUID tenantId = TestFixtures.TENANT_ID;
		UUID targetUserId = TestFixtures.USER_ID;
		User systemUser = TestFixtures.activeUser();
		systemUser.setUserType("SYSTEM");
		when(tenantService.requireTenant(tenantId)).thenReturn(TestFixtures.tenant());
		when(userAdminService.requireUser(targetUserId)).thenReturn(systemUser);
		when(tenantMembershipMapper.findByTenantIdAndUserId(tenantId, targetUserId))
				.thenReturn(TestFixtures.membership(tenantId, targetUserId));

		UserExternalIdRequest req = new UserExternalIdRequest();
		req.setTenantId(tenantId);
		req.setSystem("notes");
		req.setExternalId("ext-123");

		assertThatThrownBy(() -> service().upsert(targetUserId, req))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("系统账号");
		verifyNoInteractions(userExternalIdMapper);
	}

	@Test
	void listForTenant_allowsTenantAdminForMember() {
		UUID tenantId = TestFixtures.TENANT_ID;
		UUID otherTenantId = UUID.randomUUID();
		UUID targetUserId = TestFixtures.USER_ID;

		when(authorization.isPlatformAdmin()).thenReturn(false);
		when(tenantMembershipMapper.findByTenantIdAndUserId(tenantId, targetUserId))
				.thenReturn(TestFixtures.membership(tenantId, targetUserId));

		UserExternalId row1 = new UserExternalId();
		row1.setUserId(targetUserId);
		row1.setTenantId(tenantId);
		row1.setSystem("notes");
		row1.setExternalId("notes-1");

		UserExternalId row2 = new UserExternalId();
		row2.setUserId(targetUserId);
		row2.setTenantId(otherTenantId);
		row2.setSystem("desk");
		row2.setExternalId("desk-other");

		when(userExternalIdMapper.findByUserId(targetUserId)).thenReturn(List.of(row1, row2));

		List<UserExternalIdResponse> out = service().list(targetUserId, tenantId);
		verify(authorization).requireTenantAccess(tenantId);
		assertThat(out).hasSize(1);
		assertThat(out.get(0).getTenantId()).isEqualTo(tenantId);
		assertThat(out.get(0).getExternalId()).isEqualTo("notes-1");
	}
}
