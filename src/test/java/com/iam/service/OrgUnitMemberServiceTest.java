package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.OrgUnit;
import com.iam.domain.TenantMembership;
import com.iam.domain.UserOrgMembership;
import com.iam.domain.UserOrgUnitView;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrgUnitMemberServiceTest {

	private static final UUID ORG_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

	@Mock
	private OrgUnitMapper orgUnitMapper;
	@Mock
	private UserOrgMembershipMapper userOrgMembershipMapper;
	@Mock
	private TenantMembershipMapper tenantMembershipMapper;
	@Mock
	private UserMapper userMapper;
	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private AdminAuditService adminAuditService;

	@InjectMocks
	private OrgUnitMemberService service;

	private OrgUnit org(String status) {
		OrgUnit orgUnit = TestFixtures.orgUnit(ORG_ID, TestFixtures.TENANT_ID, "sales_cn", null, 0, "/sales_cn");
		orgUnit.setStatus(status);
		return orgUnit;
	}

	private UserOrgMembership membership(UUID orgUnitId) {
		UserOrgMembership membership = new UserOrgMembership();
		membership.setTenantId(TestFixtures.TENANT_ID);
		membership.setUserId(TestFixtures.USER_ID);
		membership.setOrgUnitId(orgUnitId);
		return membership;
	}

	@Test
	void addMember_insertsAndAudits() {
		when(orgUnitMapper.findById(ORG_ID)).thenReturn(org("ACTIVE"));
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(TestFixtures.activeUser());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(new TenantMembership());
		when(userOrgMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(List.of());

		service.addMember(TestFixtures.TENANT_ID, ORG_ID, TestFixtures.USER_ID);

		verify(authorization).requireTenantAccess(TestFixtures.TENANT_ID);
		verify(userOrgMembershipMapper).insert(argThat(m -> ORG_ID.equals(m.getOrgUnitId())
				&& TestFixtures.USER_ID.equals(m.getUserId()) && Boolean.FALSE.equals(m.getIsPrimary())));
		verify(adminAuditService).record(eq(OrgUnitMemberService.TABLE), eq(TestFixtures.USER_ID),
				eq(AdminAuditService.CREATE), isNull(), argThat(after -> "/sales_cn".equals(after.get("orgUnitPath"))));
	}

	@Test
	void addMember_isIdempotentWhenAlreadyMember() {
		when(orgUnitMapper.findById(ORG_ID)).thenReturn(org("ACTIVE"));
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(TestFixtures.activeUser());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(new TenantMembership());
		when(userOrgMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(List.of(membership(ORG_ID)));

		service.addMember(TestFixtures.TENANT_ID, ORG_ID, TestFixtures.USER_ID);

		verify(userOrgMembershipMapper, never()).insert(any());
		verifyNoInteractions(adminAuditService);
	}

	@Test
	void addMember_rejectsDisabledOrg() {
		when(orgUnitMapper.findById(ORG_ID)).thenReturn(org("DISABLED"));

		assertThatThrownBy(() -> service.addMember(TestFixtures.TENANT_ID, ORG_ID, TestFixtures.USER_ID))
				.isInstanceOf(BusinessException.class)
				.hasMessage("Cannot add members to a disabled org unit");
		verify(userOrgMembershipMapper, never()).insert(any());
	}

	@Test
	void addMember_rejectsUserOutsideTenant() {
		when(orgUnitMapper.findById(ORG_ID)).thenReturn(org("ACTIVE"));
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(TestFixtures.activeUser());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID)).thenReturn(null);

		assertThatThrownBy(() -> service.addMember(TestFixtures.TENANT_ID, ORG_ID, TestFixtures.USER_ID))
				.hasMessage("User is not a member of this tenant");
		verify(userOrgMembershipMapper, never()).insert(any());
	}

	@Test
	void addMember_rejectsOrgFromOtherTenant() {
		OrgUnit foreign = org("ACTIVE");
		foreign.setTenantId(UUID.randomUUID());
		when(orgUnitMapper.findById(ORG_ID)).thenReturn(foreign);

		assertThatThrownBy(() -> service.addMember(TestFixtures.TENANT_ID, ORG_ID, TestFixtures.USER_ID))
				.hasMessage("Org unit not found");
	}

	@Test
	void removeMember_deletesAndAudits() {
		when(orgUnitMapper.findById(ORG_ID)).thenReturn(org("ACTIVE"));
		when(userOrgMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(List.of(membership(ORG_ID)));

		service.removeMember(TestFixtures.TENANT_ID, ORG_ID, TestFixtures.USER_ID);

		verify(userOrgMembershipMapper).delete(TestFixtures.TENANT_ID, TestFixtures.USER_ID, ORG_ID);
		verify(adminAuditService).record(eq(OrgUnitMemberService.TABLE), eq(TestFixtures.USER_ID), eq(AdminAuditService.DELETE),
				argThat(before -> ORG_ID.equals(before.get("orgUnitId"))), isNull());
	}

	@Test
	void removeMember_notFoundWhenNotMember() {
		when(orgUnitMapper.findById(ORG_ID)).thenReturn(org("ACTIVE"));
		when(userOrgMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(List.of(membership(UUID.randomUUID())));

		assertThatThrownBy(() -> service.removeMember(TestFixtures.TENANT_ID, ORG_ID, TestFixtures.USER_ID))
				.hasMessage("User is not a member of this org unit");
		verify(userOrgMembershipMapper, never()).delete(any(), any(), any());
	}

	@Test
	void resolveFilter_noOrgUnit_returnsNone() {
		assertThat(service.resolveFilter(TestFixtures.TENANT_ID, null, true)).isSameAs(OrgUnitMemberService.UserOrgFilter.NONE);
		verifyNoInteractions(orgUnitMapper);
	}

	@Test
	void resolveFilter_requiresTenantId() {
		assertThatThrownBy(() -> service.resolveFilter(null, ORG_ID, false))
				.hasMessage("tenantId is required when filtering by orgUnitId");
	}

	@Test
	void resolveFilter_directOnly_hasNoPathPattern() {
		when(orgUnitMapper.findById(ORG_ID)).thenReturn(org("ACTIVE"));

		var filter = service.resolveFilter(TestFixtures.TENANT_ID, ORG_ID, false);

		assertThat(filter.orgUnitId()).isEqualTo(ORG_ID);
		assertThat(filter.descendantPathPattern()).isNull();
	}

	@Test
	void resolveFilter_includeSub_usesEscapedSlashBoundedPattern() {
		when(orgUnitMapper.findById(ORG_ID)).thenReturn(org("ACTIVE"));

		var filter = service.resolveFilter(TestFixtures.TENANT_ID, ORG_ID, true);

		assertThat(filter.descendantPathPattern()).isEqualTo("/sales\\_cn/%");
	}

	@Test
	void orgUnitsByUser_groupsRowsByUser_andSkipsQueryForEmptyInput() {
		UUID other = UUID.randomUUID();
		UserOrgUnitView a = view(TestFixtures.USER_ID, "/a", true);
		UserOrgUnitView b = view(TestFixtures.USER_ID, "/b", false);
		UserOrgUnitView c = view(other, "/c", false);
		when(userOrgMembershipMapper.findOrgUnitViewsByUserIds(TestFixtures.TENANT_ID, List.of(TestFixtures.USER_ID, other)))
				.thenReturn(List.of(a, b, c));

		var map = service.orgUnitsByUser(TestFixtures.TENANT_ID, List.of(TestFixtures.USER_ID, other));

		assertThat(map.get(TestFixtures.USER_ID)).extracting("path").containsExactly("/a", "/b");
		assertThat(map.get(TestFixtures.USER_ID).get(0).isPrimary()).isTrue();
		assertThat(map.get(other)).hasSize(1);
		assertThat(service.orgUnitsByUser(TestFixtures.TENANT_ID, List.of())).isEmpty();
	}

	private static UserOrgUnitView view(UUID userId, String path, boolean primary) {
		UserOrgUnitView view = new UserOrgUnitView();
		view.setUserId(userId);
		view.setTenantId(TestFixtures.TENANT_ID);
		view.setOrgUnitId(UUID.randomUUID());
		view.setCode(path.substring(1));
		view.setName(path.substring(1));
		view.setPath(path);
		view.setStatus("ACTIVE");
		view.setIsPrimary(primary);
		return view;
	}
}
