package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.OrgUnit;
import com.iam.domain.OrgUnitMemberCount;
import com.iam.dto.OrgUnitCreateRequest;
import com.iam.dto.OrgUnitUpdateRequest;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatcher;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrgUnitServiceTest {

	@Mock
	private OrgUnitMapper orgUnitMapper;
	@Mock
	private TenantService tenantService;
	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private AdminAuditService adminAuditService;
	@Mock
	private UserOrgMembershipMapper userOrgMembershipMapper;
	@Mock
	private OrgUnitMemberService orgUnitMemberService;

	@InjectMocks
	private OrgUnitService orgUnitService;

	@Test
	void listTree_buildsHierarchy() {
		UUID rootId = UUID.randomUUID();
		UUID childId = UUID.randomUUID();
		OrgUnit root = TestFixtures.orgUnit(rootId, TestFixtures.TENANT_ID, "root", null, 0, "/root");
		OrgUnit child = TestFixtures.orgUnit(childId, TestFixtures.TENANT_ID, "child", rootId, 1, "/root/child");
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(List.of(root, child));

		var tree = orgUnitService.listTree(TestFixtures.TENANT_ID);

		assertThat(tree).hasSize(1);
		assertThat(tree.get(0).getChildren()).hasSize(1);
		assertThat(tree.get(0).getChildren().get(0).getCode()).isEqualTo("child");
	}

	@Test
	void create_rejectsDuplicateCode() {
		OrgUnitCreateRequest request = new OrgUnitCreateRequest();
		request.setCode("sales");
		request.setName("Sales");
		when(orgUnitMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "sales")).thenReturn(new OrgUnit());

		assertThatThrownBy(() -> orgUnitService.create(TestFixtures.TENANT_ID, request))
				.hasMessage("Org unit code already exists");
	}

	@Test
	void create_setsRootPathAndDepth() {
		OrgUnitCreateRequest request = new OrgUnitCreateRequest();
		request.setCode("sales");
		request.setName("Sales");
		OrgUnit created = TestFixtures.orgUnit(UUID.randomUUID(), TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
		when(orgUnitMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "sales")).thenReturn(null);
		when(orgUnitMapper.findById(any())).thenReturn(created);

		var response = orgUnitService.create(TestFixtures.TENANT_ID, request);

		assertThat(response.getPath()).isEqualTo("/sales");
		verify(orgUnitMapper).insert(any(OrgUnit.class));
		verify(orgUnitMemberService, never()).addMember(any(), any(), any());
		verify(orgUnitMemberService, never()).removeMember(any(), any(), any());
	}

	@Test
	void update_rejectsSelfParent() {
		UUID orgId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setParentId(orgId);
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);

		assertThatThrownBy(() -> orgUnitService.update(TestFixtures.TENANT_ID, orgId, request))
				.hasMessage("An org unit cannot be its own parent");
	}

	@Test
	void softDelete_disablesOrgUnit() {
		UUID orgId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
		orgUnit.setStatus("DISABLED");
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);

		orgUnitService.softDelete(TestFixtures.TENANT_ID, orgId);

		verify(orgUnitMapper).updateStatus(orgId, "DISABLED");
	}

	@Test
	void listTree_requiresTenantAccess() {
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(List.of());

		orgUnitService.listTree(TestFixtures.TENANT_ID);

		verify(authorization).requireTenantAccess(TestFixtures.TENANT_ID);
		verify(tenantService).requireTenant(TestFixtures.TENANT_ID);
	}

	@Test
	void create_withParent_setsPathAndDepth() {
		UUID parentId = UUID.randomUUID();
		OrgUnit parent = TestFixtures.orgUnit(parentId, TestFixtures.TENANT_ID, "root", null, 0, "/root");
		OrgUnitCreateRequest request = new OrgUnitCreateRequest();
		request.setCode("child");
		request.setName("Child");
		request.setParentId(parentId);
		when(orgUnitMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "child")).thenReturn(null);
		when(orgUnitMapper.findById(any())).thenAnswer(invocation -> {
			UUID id = invocation.getArgument(0);
			if (parentId.equals(id)) {
				return parent;
			}
			return TestFixtures.orgUnit(id, TestFixtures.TENANT_ID, "child", parentId, 1, "/root/child");
		});

		var response = orgUnitService.create(TestFixtures.TENANT_ID, request);

		assertThat(response.getPath()).isEqualTo("/root/child");
		assertThat(response.getDepth()).isEqualTo(1);
	}

	@Test
	void update_updatesName() {
		UUID orgId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setName("Sales Team");
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);

		assertThat(orgUnitService.update(TestFixtures.TENANT_ID, orgId, request).getName()).isEqualTo("Sales Team");
		verify(orgUnitMapper).update(orgUnit);
	}

	@Test
	void update_rejectsDuplicateCodeOnRename() {
		UUID orgId = UUID.randomUUID();
		UUID otherId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
		OrgUnit other = TestFixtures.orgUnit(otherId, TestFixtures.TENANT_ID, "marketing", null, 0, "/marketing");
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setCode("marketing");
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);
		when(orgUnitMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "marketing")).thenReturn(other);

		assertThatThrownBy(() -> orgUnitService.update(TestFixtures.TENANT_ID, orgId, request))
				.hasMessage("Org unit code already exists");
	}

	@Test
	void update_throwsWhenOrgUnitNotFound() {
		UUID orgId = UUID.randomUUID();
		when(orgUnitMapper.findById(orgId)).thenReturn(null);

		assertThatThrownBy(() -> orgUnitService.update(TestFixtures.TENANT_ID, orgId, new OrgUnitUpdateRequest()))
				.hasMessage("Org unit not found");
	}

	@Test
	void update_throwsWhenOrgUnitInWrongTenant() {
		UUID orgId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, UUID.randomUUID(), "sales", null, 0, "/sales");
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);

		assertThatThrownBy(() -> orgUnitService.update(TestFixtures.TENANT_ID, orgId, new OrgUnitUpdateRequest()))
				.hasMessage("Org unit not found");
	}

	@Test
	void update_codeChange_rebasesDescendantPathsAndAuditsEach() {
		UUID orgId = UUID.randomUUID();
		UUID childId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
		OrgUnit childBefore = TestFixtures.orgUnit(childId, TestFixtures.TENANT_ID, "east", orgId, 1, "/sales/east");
		OrgUnit childAfter = TestFixtures.orgUnit(childId, TestFixtures.TENANT_ID, "east", orgId, 1, "/biz/east");
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setCode("biz");
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);
		when(orgUnitMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "biz")).thenReturn(null);
		when(orgUnitMapper.findDescendants(TestFixtures.TENANT_ID, "/sales")).thenReturn(List.of(childBefore));
		when(orgUnitMapper.rebaseDescendants(TestFixtures.TENANT_ID, "/sales", "/biz", 0)).thenReturn(1);
		when(orgUnitMapper.findDescendants(TestFixtures.TENANT_ID, "/biz")).thenReturn(List.of(childAfter));

		var response = orgUnitService.update(TestFixtures.TENANT_ID, orgId, request);

		assertThat(response.getPath()).isEqualTo("/biz");
		InOrder inOrder = inOrder(orgUnitMapper);
		inOrder.verify(orgUnitMapper).update(orgUnit);
		inOrder.verify(orgUnitMapper).rebaseDescendants(TestFixtures.TENANT_ID, "/sales", "/biz", 0);
		verify(adminAuditService).record(eq("org_units"), eq(childId), eq(AdminAuditService.UPDATE),
				argThat(pathIs("/sales/east")), argThat(pathIs("/biz/east")));
	}

	@Test
	void update_moveUnderNewParent_rebasesDescendantsWithDepthDelta() {
		UUID orgId = UUID.randomUUID();
		UUID xId = UUID.randomUUID();
		UUID yId = UUID.randomUUID();
		UUID childId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "a", null, 0, "/a");
		OrgUnit x = TestFixtures.orgUnit(xId, TestFixtures.TENANT_ID, "x", null, 0, "/x");
		OrgUnit y = TestFixtures.orgUnit(yId, TestFixtures.TENANT_ID, "y", xId, 1, "/x/y");
		OrgUnit childBefore = TestFixtures.orgUnit(childId, TestFixtures.TENANT_ID, "c", orgId, 1, "/a/c");
		OrgUnit childAfter = TestFixtures.orgUnit(childId, TestFixtures.TENANT_ID, "c", orgId, 3, "/x/y/a/c");
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setParentId(yId);
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);
		when(orgUnitMapper.findById(yId)).thenReturn(y);
		when(orgUnitMapper.findById(xId)).thenReturn(x);
		when(orgUnitMapper.findDescendants(TestFixtures.TENANT_ID, "/a")).thenReturn(List.of(childBefore));
		when(orgUnitMapper.rebaseDescendants(TestFixtures.TENANT_ID, "/a", "/x/y/a", 2)).thenReturn(1);
		when(orgUnitMapper.findDescendants(TestFixtures.TENANT_ID, "/x/y/a")).thenReturn(List.of(childAfter));

		var response = orgUnitService.update(TestFixtures.TENANT_ID, orgId, request);

		assertThat(response.getParentId()).isEqualTo(yId);
		assertThat(response.getPath()).isEqualTo("/x/y/a");
		assertThat(response.getDepth()).isEqualTo(2);
		verify(orgUnitMapper).rebaseDescendants(TestFixtures.TENANT_ID, "/a", "/x/y/a", 2);
		verify(adminAuditService).record(eq("org_units"), eq(childId), eq(AdminAuditService.UPDATE),
				argThat(pathIs("/a/c")), argThat(pathIs("/x/y/a/c")));
	}

	@Test
	void update_rejectsMoveUnderOwnDescendant() {
		UUID aId = UUID.randomUUID();
		UUID bId = UUID.randomUUID();
		UUID cId = UUID.randomUUID();
		OrgUnit a = TestFixtures.orgUnit(aId, TestFixtures.TENANT_ID, "a", null, 0, "/a");
		OrgUnit b = TestFixtures.orgUnit(bId, TestFixtures.TENANT_ID, "b", aId, 1, "/a/b");
		OrgUnit c = TestFixtures.orgUnit(cId, TestFixtures.TENANT_ID, "c", bId, 2, "/a/b/c");
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setParentId(cId);
		when(orgUnitMapper.findById(aId)).thenReturn(a);
		when(orgUnitMapper.findById(bId)).thenReturn(b);
		when(orgUnitMapper.findById(cId)).thenReturn(c);

		assertThatThrownBy(() -> orgUnitService.update(TestFixtures.TENANT_ID, aId, request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("An org unit cannot be moved under its own descendant");
		verify(orgUnitMapper, never()).update(any(OrgUnit.class));
		verify(orgUnitMapper, never()).rebaseDescendants(any(), any(), any(), anyInt());
		verify(adminAuditService, never()).record(any(), any(UUID.class), any(), any(), any());
	}

	@Test
	void update_moveDetectsCycleByParentIdEvenWhenPathsAreStale() {
		UUID aId = UUID.randomUUID();
		UUID bId = UUID.randomUUID();
		OrgUnit a = TestFixtures.orgUnit(aId, TestFixtures.TENANT_ID, "a", null, 0, "/a");
		OrgUnit staleChild = TestFixtures.orgUnit(bId, TestFixtures.TENANT_ID, "b", aId, 1, "/old/b");
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setParentId(bId);
		when(orgUnitMapper.findById(aId)).thenReturn(a);
		when(orgUnitMapper.findById(bId)).thenReturn(staleChild);

		assertThatThrownBy(() -> orgUnitService.update(TestFixtures.TENANT_ID, aId, request))
				.hasMessage("An org unit cannot be moved under its own descendant");
		verify(orgUnitMapper, never()).update(any(OrgUnit.class));
	}

	@Test
	void update_moveTerminatesOnCorruptAncestorLoopNotContainingSelf() {
		UUID orgId = UUID.randomUUID();
		UUID xId = UUID.randomUUID();
		UUID yId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "a", null, 0, "/a");
		OrgUnit x = TestFixtures.orgUnit(xId, TestFixtures.TENANT_ID, "x", yId, 0, "/x");
		OrgUnit y = TestFixtures.orgUnit(yId, TestFixtures.TENANT_ID, "y", xId, 0, "/y");
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setParentId(xId);
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);
		when(orgUnitMapper.findById(xId)).thenReturn(x);
		when(orgUnitMapper.findById(yId)).thenReturn(y);

		var response = orgUnitService.update(TestFixtures.TENANT_ID, orgId, request);

		assertThat(response.getPath()).isEqualTo("/x/a");
		verify(orgUnitMapper).update(orgUnit);
		verify(orgUnitMapper, never()).rebaseDescendants(any(), any(), any(), anyInt());
	}

	@Test
	void update_nameOnly_doesNotTouchDescendants() {
		UUID orgId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setName("Sales Team");
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);

		orgUnitService.update(TestFixtures.TENANT_ID, orgId, request);

		verify(orgUnitMapper, never()).findDescendants(any(), any());
		verify(orgUnitMapper, never()).rebaseDescendants(any(), any(), any(), anyInt());
	}

	@Test
	void update_codeChangeWithoutDescendants_skipsBulkUpdate() {
		UUID orgId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setCode("biz");
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);
		when(orgUnitMapper.findDescendants(TestFixtures.TENANT_ID, "/sales")).thenReturn(List.of());

		assertThat(orgUnitService.update(TestFixtures.TENANT_ID, orgId, request).getPath()).isEqualTo("/biz");
		verify(orgUnitMapper, never()).rebaseDescendants(any(), any(), any(), anyInt());
	}

	private static ArgumentMatcher<Map<String, Object>> pathIs(String path) {
		return snapshot -> snapshot != null && path.equals(snapshot.get("path"));
	}

	@Test
	void listTree_attachesDirectAndTotalMemberCounts() {
		UUID rootId = UUID.randomUUID();
		UUID childId = UUID.randomUUID();
		OrgUnit root = TestFixtures.orgUnit(rootId, TestFixtures.TENANT_ID, "root", null, 0, "/root");
		OrgUnit child = TestFixtures.orgUnit(childId, TestFixtures.TENANT_ID, "child", rootId, 1, "/root/child");
		OrgUnitMemberCount rootCount = new OrgUnitMemberCount();
		rootCount.setOrgUnitId(rootId);
		rootCount.setDirectCount(1);
		rootCount.setTotalCount(3);
		when(orgUnitMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(List.of(root, child));
		when(userOrgMembershipMapper.countMembersByTenant(TestFixtures.TENANT_ID)).thenReturn(List.of(rootCount));

		var tree = orgUnitService.listTree(TestFixtures.TENANT_ID);

		assertThat(tree.get(0).getMemberCount()).isEqualTo(1L);
		assertThat(tree.get(0).getTotalMemberCount()).isEqualTo(3L);
		assertThat(tree.get(0).getChildren().get(0).getMemberCount()).isZero();
		assertThat(tree.get(0).getChildren().get(0).getTotalMemberCount()).isZero();
	}

	@Test
	void create_rejectsDisabledParent() {
		UUID parentId = UUID.randomUUID();
		OrgUnit parent = TestFixtures.orgUnit(parentId, TestFixtures.TENANT_ID, "root", null, 0, "/root");
		parent.setStatus("DISABLED");
		OrgUnitCreateRequest request = new OrgUnitCreateRequest();
		request.setCode("child");
		request.setName("Child");
		request.setParentId(parentId);
		when(orgUnitMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "child")).thenReturn(null);
		when(orgUnitMapper.findById(parentId)).thenReturn(parent);

		assertThatThrownBy(() -> orgUnitService.create(TestFixtures.TENANT_ID, request))
				.hasMessage("Cannot create an org unit under a disabled parent");
		verify(orgUnitMapper, never()).insert(any(OrgUnit.class));
	}

	@Test
	void update_rejectsMoveUnderDisabledParent() {
		UUID orgId = UUID.randomUUID();
		UUID parentId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "a", null, 0, "/a");
		OrgUnit parent = TestFixtures.orgUnit(parentId, TestFixtures.TENANT_ID, "x", null, 0, "/x");
		parent.setStatus("DISABLED");
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setParentId(parentId);
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);
		when(orgUnitMapper.findById(parentId)).thenReturn(parent);

		assertThatThrownBy(() -> orgUnitService.update(TestFixtures.TENANT_ID, orgId, request))
				.hasMessage("Cannot move an org unit under a disabled parent");
		verify(orgUnitMapper, never()).update(any(OrgUnit.class));
	}

	@Test
	void update_moveToRoot_rebasesDescendantsWithNegativeDepthDelta() {
		UUID parentId = UUID.randomUUID();
		UUID orgId = UUID.randomUUID();
		UUID childId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "b", parentId, 1, "/a/b");
		OrgUnit childBefore = TestFixtures.orgUnit(childId, TestFixtures.TENANT_ID, "c", orgId, 2, "/a/b/c");
		OrgUnit childAfter = TestFixtures.orgUnit(childId, TestFixtures.TENANT_ID, "c", orgId, 1, "/b/c");
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setMoveToRoot(true);
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);
		when(orgUnitMapper.findDescendants(TestFixtures.TENANT_ID, "/a/b")).thenReturn(List.of(childBefore));
		when(orgUnitMapper.rebaseDescendants(TestFixtures.TENANT_ID, "/a/b", "/b", -1)).thenReturn(1);
		when(orgUnitMapper.findDescendants(TestFixtures.TENANT_ID, "/b")).thenReturn(List.of(childAfter));

		var response = orgUnitService.update(TestFixtures.TENANT_ID, orgId, request);

		assertThat(response.getParentId()).isNull();
		assertThat(response.getPath()).isEqualTo("/b");
		assertThat(response.getDepth()).isZero();
		verify(orgUnitMapper).rebaseDescendants(TestFixtures.TENANT_ID, "/a/b", "/b", -1);
		verify(adminAuditService).record(eq("org_units"), eq(orgId), eq(AdminAuditService.UPDATE),
				argThat(before -> parentId.equals(before.get("parentId"))),
				argThat(after -> after.get("parentId") == null && "/b".equals(after.get("path"))));
	}

	@Test
	void update_rejectsMoveToRootTogetherWithParentId() {
		UUID orgId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "b", UUID.randomUUID(), 1, "/a/b");
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setMoveToRoot(true);
		request.setParentId(UUID.randomUUID());
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);

		assertThatThrownBy(() -> orgUnitService.update(TestFixtures.TENANT_ID, orgId, request))
				.hasMessage("moveToRoot and parentId cannot be used together");
		verify(orgUnitMapper, never()).update(any(OrgUnit.class));
	}

	@Test
	void update_clearLeader_setsLeaderToNullAndAudits() {
		UUID orgId = UUID.randomUUID();
		UUID leaderId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
		orgUnit.setLeaderUserId(leaderId);
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setClearLeader(true);
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);

		var response = orgUnitService.update(TestFixtures.TENANT_ID, orgId, request);

		assertThat(response.getLeaderUserId()).isNull();
		verify(adminAuditService).record(eq("org_units"), eq(orgId), eq(AdminAuditService.UPDATE),
				argThat(before -> leaderId.equals(before.get("leaderUserId"))),
				argThat(after -> after.get("leaderUserId") == null));
		verify(orgUnitMapper, never()).rebaseDescendants(any(), any(), any(), anyInt());
		verify(orgUnitMemberService, never()).addMember(any(), any(), any());
		verify(orgUnitMemberService, never()).removeMember(any(), any(), any());
	}

	@Test
	void update_rejectsClearLeaderTogetherWithLeaderUserId() {
		UUID orgId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setClearLeader(true);
		request.setLeaderUserId(UUID.randomUUID());
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);

		assertThatThrownBy(() -> orgUnitService.update(TestFixtures.TENANT_ID, orgId, request))
				.hasMessage("clearLeader and leaderUserId cannot be used together");
		verify(orgUnitMapper, never()).update(any(OrgUnit.class));
	}


	@Test
	void create_withLeader_addsLeaderToMembership() {
		UUID leaderId = TestFixtures.USER_ID;
		OrgUnitCreateRequest request = new OrgUnitCreateRequest();
		request.setCode("sales");
		request.setName("Sales");
		request.setLeaderUserId(leaderId);
		when(orgUnitMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "sales")).thenReturn(null);
		when(orgUnitMapper.findById(any())).thenAnswer(invocation -> {
			UUID id = invocation.getArgument(0);
			OrgUnit created = TestFixtures.orgUnit(id, TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
			created.setLeaderUserId(leaderId);
			return created;
		});

		var response = orgUnitService.create(TestFixtures.TENANT_ID, request);

		assertThat(response.getLeaderUserId()).isEqualTo(leaderId);
		verify(orgUnitMemberService).addMember(eq(TestFixtures.TENANT_ID), eq(response.getId()), eq(leaderId));
		verify(orgUnitMemberService, never()).removeMember(any(), any(), any());
	}

	@Test
	void create_withoutLeader_doesNotAddMembership() {
		OrgUnitCreateRequest request = new OrgUnitCreateRequest();
		request.setCode("sales");
		request.setName("Sales");
		OrgUnit created = TestFixtures.orgUnit(UUID.randomUUID(), TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
		when(orgUnitMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "sales")).thenReturn(null);
		when(orgUnitMapper.findById(any())).thenReturn(created);

		orgUnitService.create(TestFixtures.TENANT_ID, request);

		verify(orgUnitMemberService, never()).addMember(any(), any(), any());
		verify(orgUnitMemberService, never()).removeMember(any(), any(), any());
	}

	@Test
	void update_changeLeader_addsNewLeaderAndKeepsPreviousMembership() {
		UUID orgId = UUID.randomUUID();
		UUID previousLeader = UUID.randomUUID();
		UUID newLeader = TestFixtures.USER_ID;
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
		orgUnit.setLeaderUserId(previousLeader);
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setLeaderUserId(newLeader);
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);

		var response = orgUnitService.update(TestFixtures.TENANT_ID, orgId, request);

		assertThat(response.getLeaderUserId()).isEqualTo(newLeader);
		verify(orgUnitMemberService).addMember(TestFixtures.TENANT_ID, orgId, newLeader);
		verify(orgUnitMemberService, never()).removeMember(any(), any(), any());
		verify(orgUnitMemberService, never()).removeMember(eq(TestFixtures.TENANT_ID), eq(orgId), eq(previousLeader));
	}

	@Test
	void update_setLeaderWhenAlreadyMember_isIdempotent() {
		UUID orgId = UUID.randomUUID();
		UUID leaderId = TestFixtures.USER_ID;
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
		orgUnit.setLeaderUserId(leaderId);
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setLeaderUserId(leaderId);
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);

		var response = orgUnitService.update(TestFixtures.TENANT_ID, orgId, request);

		assertThat(response.getLeaderUserId()).isEqualTo(leaderId);
		verify(orgUnitMemberService).addMember(TestFixtures.TENANT_ID, orgId, leaderId);
		verify(orgUnitMemberService, never()).removeMember(any(), any(), any());
	}

	@Test
	void update_clearLeader_doesNotRemovePreviousLeaderMembership() {
		UUID orgId = UUID.randomUUID();
		UUID previousLeader = TestFixtures.USER_ID;
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "sales", null, 0, "/sales");
		orgUnit.setLeaderUserId(previousLeader);
		OrgUnitUpdateRequest request = new OrgUnitUpdateRequest();
		request.setClearLeader(true);
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);

		var response = orgUnitService.update(TestFixtures.TENANT_ID, orgId, request);

		assertThat(response.getLeaderUserId()).isNull();
		verify(orgUnitMemberService, never()).addMember(any(), any(), any());
		verify(orgUnitMemberService, never()).removeMember(any(), any(), any());
	}

	@Test
	void enable_reactivatesWhenParentActive() {
		UUID parentId = UUID.randomUUID();
		UUID orgId = UUID.randomUUID();
		OrgUnit parent = TestFixtures.orgUnit(parentId, TestFixtures.TENANT_ID, "a", null, 0, "/a");
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "b", parentId, 1, "/a/b");
		orgUnit.setStatus("DISABLED");
		OrgUnit enabled = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "b", parentId, 1, "/a/b");
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit, enabled);
		when(orgUnitMapper.findById(parentId)).thenReturn(parent);

		var response = orgUnitService.enable(TestFixtures.TENANT_ID, orgId);

		assertThat(response.getStatus()).isEqualTo("ACTIVE");
		verify(authorization).requireTenantAccess(TestFixtures.TENANT_ID);
		verify(orgUnitMapper).updateStatus(orgId, "ACTIVE");
		verify(adminAuditService).record(eq("org_units"), eq(orgId), eq(AdminAuditService.UPDATE),
				argThat(before -> "DISABLED".equals(before.get("status"))),
				argThat(after -> "ACTIVE".equals(after.get("status"))));
	}

	@Test
	void enable_rejectsWhenParentDisabled() {
		UUID parentId = UUID.randomUUID();
		UUID orgId = UUID.randomUUID();
		OrgUnit parent = TestFixtures.orgUnit(parentId, TestFixtures.TENANT_ID, "a", null, 0, "/a");
		parent.setStatus("DISABLED");
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "b", parentId, 1, "/a/b");
		orgUnit.setStatus("DISABLED");
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);
		when(orgUnitMapper.findById(parentId)).thenReturn(parent);

		assertThatThrownBy(() -> orgUnitService.enable(TestFixtures.TENANT_ID, orgId))
				.isInstanceOf(BusinessException.class)
				.hasMessage("Cannot enable an org unit while its parent is disabled; enable the parent first");
		verify(orgUnitMapper, never()).updateStatus(any(), any());
	}

	@Test
	void enable_isNoOpWhenAlreadyActive() {
		UUID orgId = UUID.randomUUID();
		OrgUnit orgUnit = TestFixtures.orgUnit(orgId, TestFixtures.TENANT_ID, "a", null, 0, "/a");
		when(orgUnitMapper.findById(orgId)).thenReturn(orgUnit);

		assertThat(orgUnitService.enable(TestFixtures.TENANT_ID, orgId).getStatus()).isEqualTo("ACTIVE");
		verify(orgUnitMapper, never()).updateStatus(any(), any());
		verify(adminAuditService, never()).record(any(), any(UUID.class), any(), any(), any());
	}
}
