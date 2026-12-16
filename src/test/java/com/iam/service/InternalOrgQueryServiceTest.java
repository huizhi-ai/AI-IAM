package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.domain.App;
import com.iam.domain.OrgUnit;
import com.iam.dto.InternalOrgUnitResponse;
import com.iam.dto.InternalOrgUserItem;
import com.iam.dto.PageResponse;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InternalOrgQueryServiceTest {

	private static final UUID ROOT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1");
	private static final UUID SALES_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa2");
	private static final UUID EAST_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa3");
	private static final UUID DISABLED_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa4");
	private static final UUID CHILD_OF_DISABLED_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa5");
	private static final UUID USER_A = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb1");
	private static final UUID USER_B = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb2");
	private static final UUID VACANT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa6");
	private static final UUID EMPTY_BRANCH_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa7");
	private static final UUID EMPTY_LEAF_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa8");
	private static final UUID OPS_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa9");
	private static final UUID APP_NOTES_ID = UUID.fromString("cccccccc-cccc-cccc-cccc-ccccccccccc1");

	@Mock
	private TenantService tenantService;
	@Mock
	private AppAdminService appAdminService;
	@Mock
	private OrgUnitMapper orgUnitMapper;
	@Mock
	private UserMapper userMapper;
	@Mock
	private UserOrgMembershipMapper userOrgMembershipMapper;

	@InjectMocks
	private InternalOrgQueryService service;

	@Test
	void listActiveTree_prunesDisabledParentSubtree() {
		when(tenantService.requireActiveTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(sampleTree());

		List<InternalOrgUnitResponse> tree = service.listActiveTree(TestFixtures.TENANT_ID);

		assertThat(tree).extracting(InternalOrgUnitResponse::getCode).containsExactly("root");
		assertThat(tree.get(0).getChildren()).extracting(InternalOrgUnitResponse::getCode).containsExactly("sales");
		assertThat(tree.get(0).getChildren().get(0).getChildren())
				.extracting(InternalOrgUnitResponse::getCode)
				.containsExactly("east");
		assertThat(tree.get(0).getChildren()).noneMatch(node -> "disabled".equals(node.getCode()));
		assertThat(tree).flatExtracting(this::flatten)
				.extracting(InternalOrgUnitResponse::getCode)
				.containsExactly("root", "sales", "east")
				.doesNotContain("disabled", "hidden");
	}

	@Test
	void listActiveTree_doesNotPromoteChildOfDisabledParentToRoot() {
		when(tenantService.requireActiveTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(sampleTree());

		List<InternalOrgUnitResponse> tree = service.listActiveTree(TestFixtures.TENANT_ID);

		assertThat(tree).extracting(InternalOrgUnitResponse::getId).containsExactly(ROOT_ID);
		assertThat(tree).flatExtracting(this::flatten)
				.extracting(InternalOrgUnitResponse::getId)
				.doesNotContain(DISABLED_ID, CHILD_OF_DISABLED_ID);
	}

	@Test
	void listActiveTree_propagatesDisabledTenant() {
		when(tenantService.requireActiveTenant(TestFixtures.TENANT_ID))
				.thenThrow(BusinessException.forbidden("Tenant is disabled"));

		assertThatThrownBy(() -> service.listActiveTree(TestFixtures.TENANT_ID))
				.isInstanceOfSatisfying(BusinessException.class, ex -> {
					assertThat(ex.getMessage()).isEqualTo("Tenant is disabled");
					assertThat(ex.getCode()).isEqualTo(ErrorCodes.FORBIDDEN);
				});
		verify(orgUnitMapper, never()).findByTenantId(any());
	}

	@Test
	void listActiveOrgUsers_requiresTenantIdAndOrgUnitId() {
		assertThatThrownBy(() -> service.listActiveOrgUsers(null, SALES_ID, false, 1, 200))
				.isInstanceOf(BusinessException.class)
				.hasMessage("tenantId is required");
		assertThatThrownBy(() -> service.listActiveOrgUsers(TestFixtures.TENANT_ID, null, false, 1, 200))
				.isInstanceOf(BusinessException.class)
				.hasMessage("orgUnitId is required");
		verify(tenantService, never()).requireActiveTenant(any());
	}

	@Test
	void listActiveOrgUsers_rejectsDisabledTenant() {
		when(tenantService.requireActiveTenant(TestFixtures.TENANT_ID))
				.thenThrow(BusinessException.forbidden("Tenant is disabled"));

		assertThatThrownBy(() -> service.listActiveOrgUsers(TestFixtures.TENANT_ID, SALES_ID, false, 1, 200))
				.hasMessage("Tenant is disabled");
	}

	@Test
	void listActiveOrgUsers_notFoundWhenOrgMissingOrForeignOrDisabled() {
		when(tenantService.requireActiveTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(sampleTree());

		assertThatThrownBy(() -> service.listActiveOrgUsers(TestFixtures.TENANT_ID, UUID.randomUUID(), false, 1, 200))
				.hasMessage("Org unit not found");
		assertThatThrownBy(() -> service.listActiveOrgUsers(TestFixtures.TENANT_ID, DISABLED_ID, false, 1, 200))
				.hasMessage("Org unit not found");
		assertThatThrownBy(() -> service.listActiveOrgUsers(TestFixtures.TENANT_ID, CHILD_OF_DISABLED_ID, true, 1, 200))
				.hasMessage("Org unit not found");
		verify(userMapper, never()).searchActiveUsersByOrgUnits(any(), any(), anyInt(), anyInt());
	}

	@Test
	void listActiveOrgUsers_includeSub_excludesSubtreeUnderDisabledIntermediateParent() {
		when(tenantService.requireActiveTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(sampleTree());
		when(userMapper.searchActiveUsersByOrgUnits(eq(TestFixtures.TENANT_ID), eq(List.of(ROOT_ID, SALES_ID, EAST_ID)),
				eq(0), eq(200))).thenReturn(List.of(item(USER_A, "a@example.com")));
		when(userMapper.countActiveIdsByOrgUnits(TestFixtures.TENANT_ID, List.of(ROOT_ID, SALES_ID, EAST_ID)))
				.thenReturn(1L);

		PageResponse<InternalOrgUserItem> page = service.listActiveOrgUsers(TestFixtures.TENANT_ID, ROOT_ID, true, 1, 200);

		assertThat(page.getItems()).extracting(InternalOrgUserItem::getId).containsExactly(USER_A);
		assertThat(page.getItems()).extracting(InternalOrgUserItem::getEmail).containsExactly("a@example.com");
		assertThat(page.getTotal()).isEqualTo(1L);
		assertThat(page.getPage()).isEqualTo(1);
		assertThat(page.getSize()).isEqualTo(200);
		verify(userMapper).searchActiveUsersByOrgUnits(TestFixtures.TENANT_ID, List.of(ROOT_ID, SALES_ID, EAST_ID), 0, 200);
	}

	@Test
	void listActiveOrgUsers_directOnly_queriesOnlySelectedOrg() {
		when(tenantService.requireActiveTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(sampleTree());
		when(userMapper.searchActiveUsersByOrgUnits(TestFixtures.TENANT_ID, List.of(SALES_ID), 0, 200))
				.thenReturn(List.of(item(USER_A, "a@example.com"), item(USER_B, null)));
		when(userMapper.countActiveIdsByOrgUnits(TestFixtures.TENANT_ID, List.of(SALES_ID))).thenReturn(2L);

		PageResponse<InternalOrgUserItem> page = service.listActiveOrgUsers(TestFixtures.TENANT_ID, SALES_ID, false, 1, 200);

		assertThat(page.getItems()).extracting(InternalOrgUserItem::getId).containsExactly(USER_A, USER_B);
		assertThat(page.getItems()).extracting(InternalOrgUserItem::getEmail).containsExactly("a@example.com", null);
		verify(userMapper).searchActiveUsersByOrgUnits(TestFixtures.TENANT_ID, List.of(SALES_ID), 0, 200);
	}

	@Test
	void listActiveOrgUsers_normalizesPageAndCapsSizeAt200() {
		when(tenantService.requireActiveTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(sampleTree());
		when(userMapper.searchActiveUsersByOrgUnits(TestFixtures.TENANT_ID, List.of(SALES_ID), 0, 200))
				.thenReturn(List.of(item(USER_A, "a@example.com")));
		when(userMapper.countActiveIdsByOrgUnits(TestFixtures.TENANT_ID, List.of(SALES_ID))).thenReturn(1L);

		PageResponse<InternalOrgUserItem> oversized = service.listActiveOrgUsers(TestFixtures.TENANT_ID, SALES_ID, false, 0, 500);
		assertThat(oversized.getPage()).isEqualTo(1);
		assertThat(oversized.getSize()).isEqualTo(200);
		verify(userMapper).searchActiveUsersByOrgUnits(TestFixtures.TENANT_ID, List.of(SALES_ID), 0, 200);

		when(userMapper.searchActiveUsersByOrgUnits(TestFixtures.TENANT_ID, List.of(SALES_ID), 0, 200))
				.thenReturn(List.of());
		PageResponse<InternalOrgUserItem> nonPositiveSize = service.listActiveOrgUsers(TestFixtures.TENANT_ID, SALES_ID, false, -3, 0);
		assertThat(nonPositiveSize.getPage()).isEqualTo(1);
		assertThat(nonPositiveSize.getSize()).isEqualTo(200);

		when(userMapper.searchActiveUsersByOrgUnits(TestFixtures.TENANT_ID, List.of(SALES_ID), 200, 200))
				.thenReturn(List.of());
		PageResponse<InternalOrgUserItem> page2 = service.listActiveOrgUsers(TestFixtures.TENANT_ID, SALES_ID, false, 2, 200);
		assertThat(page2.getPage()).isEqualTo(2);
		assertThat(page2.getSize()).isEqualTo(200);
		verify(userMapper).searchActiveUsersByOrgUnits(TestFixtures.TENANT_ID, List.of(SALES_ID), 200, 200);
	}

	@Test
	void listActiveTree_nonEmptyOnlyFalse_keepsEmptyDepartments() {
		when(tenantService.requireActiveTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(sampleTreeWithEmpties());

		List<InternalOrgUnitResponse> tree = service.listActiveTree(TestFixtures.TENANT_ID, false, "notes");

		assertThat(tree).flatExtracting(this::flatten)
				.extracting(InternalOrgUnitResponse::getCode)
				.containsExactly("root", "sales", "east", "vacant", "empty", "leaf", "ops")
				.doesNotContain("disabled", "hidden");
		verify(appAdminService, never()).requireEnabledAppByCode(any(), any());
		verify(userOrgMembershipMapper, never()).findOrgUnitIdsWithActiveDirectMembers(any(), any());
	}

	@Test
	void listActiveTree_nonEmptyOnly_prunesEmptyLeavesAndKeepsAncestors() {
		when(tenantService.requireActiveTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(sampleTreeWithEmpties());
		// east 有在职成员；hidden 虽有成员但位于停用子树，应被忽略；empty/vacant/ops 无在职成员。
		when(userOrgMembershipMapper.findOrgUnitIdsWithActiveDirectMembers(TestFixtures.TENANT_ID, null))
				.thenReturn(List.of(EAST_ID, CHILD_OF_DISABLED_ID));

		List<InternalOrgUnitResponse> tree = service.listActiveTree(TestFixtures.TENANT_ID, true, "  ");

		assertThat(tree).extracting(InternalOrgUnitResponse::getCode).containsExactly("root");
		assertThat(tree).flatExtracting(this::flatten)
				.extracting(InternalOrgUnitResponse::getCode)
				.containsExactly("root", "sales", "east")
				.doesNotContain("vacant", "empty", "leaf", "ops", "disabled", "hidden");
		verify(appAdminService, never()).requireEnabledAppByCode(any(), any());
	}

	@Test
	void listActiveTree_nonEmptyOnly_allEmpty_returnsEmptyList() {
		when(tenantService.requireActiveTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(sampleTreeWithEmpties());
		when(userOrgMembershipMapper.findOrgUnitIdsWithActiveDirectMembers(TestFixtures.TENANT_ID, null))
				.thenReturn(List.of());

		assertThat(service.listActiveTree(TestFixtures.TENANT_ID, true, null)).isEmpty();
	}

	@Test
	void listActiveTree_nonEmptyOnly_withAppCode_onlyCountsAssignedUsers() {
		when(tenantService.requireActiveTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(sampleTreeWithEmpties());
		App notes = new App();
		notes.setId(APP_NOTES_ID);
		notes.setCode("notes");
		notes.setEnabled(true);
		when(appAdminService.requireEnabledAppByCode(TestFixtures.TENANT_ID, "notes")).thenReturn(notes);
		// 只有 ops 有已开通 notes 的在职成员；sales/east 仅有其他应用成员，不计入。
		when(userOrgMembershipMapper.findOrgUnitIdsWithActiveDirectMembers(TestFixtures.TENANT_ID, APP_NOTES_ID))
				.thenReturn(List.of(OPS_ID));

		List<InternalOrgUnitResponse> tree = service.listActiveTree(TestFixtures.TENANT_ID, true, "notes");

		assertThat(tree).flatExtracting(this::flatten)
				.extracting(InternalOrgUnitResponse::getCode)
				.containsExactly("root", "ops")
				.doesNotContain("sales", "east", "vacant", "empty", "leaf");
		verify(appAdminService).requireEnabledAppByCode(TestFixtures.TENANT_ID, "notes");
	}

	@Test
	void listActiveTree_nonEmptyOnly_unknownApp_propagatesBadRequest() {
		when(tenantService.requireActiveTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(sampleTreeWithEmpties());
		when(appAdminService.requireEnabledAppByCode(TestFixtures.TENANT_ID, "missing"))
				.thenThrow(BusinessException.badRequest("当前租户未开通该应用"));

		assertThatThrownBy(() -> service.listActiveTree(TestFixtures.TENANT_ID, true, "missing"))
				.isInstanceOf(BusinessException.class)
				.hasMessage("当前租户未开通该应用");
		verify(userOrgMembershipMapper, never()).findOrgUnitIdsWithActiveDirectMembers(any(), any());
	}

	@Test
	void resolveActiveOrgScope_includeSub_skipsDisabledBranch() {
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(sampleTree());

		assertThat(service.resolveActiveOrgScope(TestFixtures.TENANT_ID, ROOT_ID, true))
				.containsExactly(ROOT_ID, SALES_ID, EAST_ID)
				.doesNotContain(DISABLED_ID, CHILD_OF_DISABLED_ID);
		assertThat(service.resolveActiveOrgScope(TestFixtures.TENANT_ID, SALES_ID, true))
				.containsExactly(SALES_ID, EAST_ID);
		assertThat(service.resolveActiveOrgScope(TestFixtures.TENANT_ID, EAST_ID, false))
				.containsExactly(EAST_ID);
	}

	private List<InternalOrgUnitResponse> flatten(InternalOrgUnitResponse node) {
		List<InternalOrgUnitResponse> rows = new java.util.ArrayList<>();
		rows.add(node);
		for (InternalOrgUnitResponse child : node.getChildren()) {
			rows.addAll(flatten(child));
		}
		return rows;
	}

	private static List<OrgUnit> sampleTree() {
		OrgUnit root = TestFixtures.orgUnit(ROOT_ID, TestFixtures.TENANT_ID, "root", null, 0, "/root");
		OrgUnit sales = TestFixtures.orgUnit(SALES_ID, TestFixtures.TENANT_ID, "sales", ROOT_ID, 1, "/root/sales");
		OrgUnit east = TestFixtures.orgUnit(EAST_ID, TestFixtures.TENANT_ID, "east", SALES_ID, 2, "/root/sales/east");
		OrgUnit disabled = TestFixtures.orgUnit(DISABLED_ID, TestFixtures.TENANT_ID, "disabled", ROOT_ID, 1,
				"/root/disabled");
		disabled.setStatus("DISABLED");
		OrgUnit hidden = TestFixtures.orgUnit(CHILD_OF_DISABLED_ID, TestFixtures.TENANT_ID, "hidden", DISABLED_ID, 2,
				"/root/disabled/hidden");
		return List.of(root, sales, east, disabled, hidden);
	}

	private static List<OrgUnit> sampleTreeWithEmpties() {
		List<OrgUnit> tree = new java.util.ArrayList<>(sampleTree());
		tree.add(TestFixtures.orgUnit(VACANT_ID, TestFixtures.TENANT_ID, "vacant", SALES_ID, 2, "/root/sales/vacant"));
		tree.add(TestFixtures.orgUnit(EMPTY_BRANCH_ID, TestFixtures.TENANT_ID, "empty", ROOT_ID, 1, "/root/empty"));
		tree.add(TestFixtures.orgUnit(EMPTY_LEAF_ID, TestFixtures.TENANT_ID, "leaf", EMPTY_BRANCH_ID, 2, "/root/empty/leaf"));
		tree.add(TestFixtures.orgUnit(OPS_ID, TestFixtures.TENANT_ID, "ops", ROOT_ID, 1, "/root/ops"));
		return tree;
	}

	private static InternalOrgUserItem item(UUID id, String email) {
		return InternalOrgUserItem.of(id, email);
	}
}
