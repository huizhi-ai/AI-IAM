package com.iam.service;

import com.iam.client.dingtalk.DingTalkDeptInfo;
import com.iam.client.dingtalk.DingTalkOrgUserInfo;
import com.iam.common.AmbiguousEmailException;
import com.iam.common.BusinessException;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.OrgUnit;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserOrgMembership;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DingTalkOrgFormalMappingServiceTest {

	private static final UUID TENANT_ID = UUID.randomUUID();

	@Mock
	private TenantMapper tenantMapper;
	@Mock
	private UserMapper userMapper;
	@Mock
	private FederatedIdentityMapper federatedIdentityMapper;
	@Mock
	private TenantMembershipMapper tenantMembershipMapper;

	private FakeOrgUnitMapper orgUnits;
	private FakeMembershipMapper memberships;
	private DingTalkOrgFormalMappingService service;

	private final Map<UUID, User> iamUsers = new HashMap<>();
	private final Set<UUID> tenantMembers = new java.util.HashSet<>();

	@BeforeEach
	void setUp() {
		orgUnits = new FakeOrgUnitMapper();
		memberships = new FakeMembershipMapper();
		service = new DingTalkOrgFormalMappingService(tenantMapper, orgUnits, userMapper, federatedIdentityMapper,
				tenantMembershipMapper, memberships);
		Tenant tenant = new Tenant();
		tenant.setId(TENANT_ID);
		tenant.setCode("demo");
		tenant.setStatus("ACTIVE");
		when(tenantMapper.findByCode("demo")).thenReturn(tenant);
		when(userMapper.findById(any())).thenAnswer(inv -> iamUsers.get((UUID) inv.getArgument(0)));
		when(userMapper.findByEmail(anyString())).thenAnswer(inv -> {
			String email = ((String) inv.getArgument(0)).toLowerCase();
			return iamUsers.values().stream().filter(u -> email.equals(u.getEmail())).findFirst().orElse(null);
		});
		when(tenantMembershipMapper.findByTenantIdAndUserId(any(), any())).thenAnswer(inv -> {
			UUID userId = inv.getArgument(1);
			if (!tenantMembers.contains(userId)) {
				return null;
			}
			TenantMembership tm = new TenantMembership();
			tm.setTenantId(TENANT_ID);
			tm.setUserId(userId);
			tm.setStatus("ACTIVE");
			return tm;
		});
	}

	// ------------------------------------------------------------------ fixtures

	private User iamUser(String email, boolean inTenant) {
		User u = new User();
		u.setId(UUID.randomUUID());
		u.setEmail(email);
		u.setDisplayName(email);
		u.setStatus("ACTIVE");
		iamUsers.put(u.getId(), u);
		if (inTenant) {
			tenantMembers.add(u.getId());
		}
		return u;
	}

	private OrgUnit manualUnit(String code, String name) {
		OrgUnit u = new OrgUnit();
		u.setId(UUID.randomUUID());
		u.setTenantId(TENANT_ID);
		u.setCode(code);
		u.setName(name);
		u.setPath("/" + code);
		u.setDepth(0);
		u.setSortOrder(0);
		u.setStatus("ACTIVE");
		orgUnits.rows.put(u.getId(), u);
		return u;
	}

	private static DingTalkDeptInfo dept(long id, Long parentId, String name) {
		DingTalkDeptInfo d = new DingTalkDeptInfo();
		d.setDeptId(id);
		d.setParentId(parentId);
		d.setName(name);
		d.setOrder((int) id);
		return d;
	}

	private static DingTalkOrgUserInfo dingUser(String userid, String unionId, String email) {
		DingTalkOrgUserInfo u = new DingTalkOrgUserInfo();
		u.setUserid(userid);
		u.setUnionId(unionId);
		u.setEmail(email);
		u.setName("name-" + userid);
		return u;
	}

	private static final class SnapshotBuilder {
		final Map<Long, DingTalkDeptInfo> depts = new LinkedHashMap<>();
		final Map<String, DingTalkOrgUserInfo> users = new LinkedHashMap<>();
		final Map<String, Set<Long>> userDepts = new HashMap<>();
		final Map<Long, List<String>> leaders = new HashMap<>();

		SnapshotBuilder dept(DingTalkDeptInfo d) {
			depts.put(d.getDeptId(), d);
			return this;
		}

		SnapshotBuilder user(DingTalkOrgUserInfo u, Long... deptIds) {
			users.put(u.getUserid(), u);
			userDepts.put(u.getUserid(), new LinkedHashSet<>(List.of(deptIds)));
			return this;
		}

		SnapshotBuilder leaders(long deptId, String... userids) {
			leaders.put(deptId, List.of(userids));
			return this;
		}

		DingTalkOrgSnapshot build() {
			return new DingTalkOrgSnapshot(depts, users, userDepts, leaders);
		}
	}

	/** 根 1 → 研发部 10 → 后端组 11；根 1 → 销售部 20。 */
	private SnapshotBuilder baseTree() {
		return new SnapshotBuilder()
				.dept(dept(1L, null, "Demo"))
				.dept(dept(10L, 1L, "研发部"))
				.dept(dept(20L, 1L, "销售部"))
				.dept(dept(11L, 10L, "后端组"));
	}

	// ------------------------------------------------------------------ tests

	@Test
	void createsUnitsUnderCorrectParentWithPathAndSkipsDingTalkRoot() {
		DingTalkOrgFormalMappingService.MappingStats stats = service.map(baseTree().build(), "demo");

		assertThat(stats.unitsCreated()).isEqualTo(3);
		assertThat(orgUnits.byDing(1L)).isNull();
		OrgUnit rd = orgUnits.byDing(10L);
		OrgUnit backend = orgUnits.byDing(11L);
		OrgUnit sales = orgUnits.byDing(20L);
		assertThat(rd.getCode()).isEqualTo("dd-10");
		assertThat(rd.getParentId()).isNull();
		assertThat(rd.getPath()).isEqualTo("/dd-10");
		assertThat(rd.getDepth()).isZero();
		assertThat(rd.getTenantId()).isEqualTo(TENANT_ID);
		assertThat(backend.getParentId()).isEqualTo(rd.getId());
		assertThat(backend.getPath()).isEqualTo("/dd-10/dd-11");
		assertThat(backend.getDepth()).isEqualTo(1);
		assertThat(backend.getName()).isEqualTo("后端组");
		assertThat(sales.getPath()).isEqualTo("/dd-20");
	}

	@Test
	void secondRunIsIdempotent() {
		User a = iamUser("a@example.com", true);
		SnapshotBuilder b = baseTree().user(dingUser("ua", null, "a@example.com"), 10L, 11L).leaders(10L, "ua");
		service.map(b.build(), "demo");
		int unitCount = orgUnits.rows.size();
		int writes = orgUnits.writes;
		int memberCount = memberships.rows.size();

		DingTalkOrgFormalMappingService.MappingStats second = service.map(b.build(), "demo");

		assertThat(second.unitsCreated()).isZero();
		assertThat(second.unitsUpdated()).isZero();
		assertThat(second.membershipsAdded()).isZero();
		assertThat(second.membershipsRemoved()).isZero();
		assertThat(second.leadersSet()).isZero();
		assertThat(orgUnits.rows).hasSize(unitCount);
		assertThat(orgUnits.writes).isEqualTo(writes);
		assertThat(memberships.rows).hasSize(memberCount);
		assertThat(orgUnits.byDing(10L).getLeaderUserId()).isEqualTo(a.getId());
	}

	@Test
	void updatesNameAndParentAndReEnables() {
		service.map(baseTree().build(), "demo");
		OrgUnit backend = orgUnits.byDing(11L);
		backend.setStatus("DISABLED");

		SnapshotBuilder moved = new SnapshotBuilder()
				.dept(dept(1L, null, "Demo"))
				.dept(dept(10L, 1L, "研发部"))
				.dept(dept(20L, 1L, "销售部"))
				.dept(dept(11L, 20L, "后端组（新）"));
		DingTalkOrgFormalMappingService.MappingStats stats = service.map(moved.build(), "demo");

		assertThat(stats.unitsUpdated()).isEqualTo(1);
		OrgUnit updated = orgUnits.byDing(11L);
		assertThat(updated.getId()).isEqualTo(backend.getId());
		assertThat(updated.getName()).isEqualTo("后端组（新）");
		assertThat(updated.getParentId()).isEqualTo(orgUnits.byDing(20L).getId());
		assertThat(updated.getPath()).isEqualTo("/dd-20/dd-11");
		assertThat(updated.getStatus()).isEqualTo("ACTIVE");
	}

	@Test
	void movingManagedDeptCascadesPathToManualChildUnits() {
		service.map(baseTree().build(), "demo");
		OrgUnit rd = orgUnits.byDing(10L);
		OrgUnit manualChild = manualUnit("rd-manual", "研发手工小组");
		manualChild.setParentId(rd.getId());
		manualChild.setPath("/dd-10/rd-manual");
		manualChild.setDepth(1);

		SnapshotBuilder moved = new SnapshotBuilder()
				.dept(dept(1L, null, "Demo"))
				.dept(dept(20L, 1L, "销售部"))
				.dept(dept(10L, 20L, "研发部"))
				.dept(dept(11L, 10L, "后端组"));
		service.map(moved.build(), "demo");

		assertThat(orgUnits.byDing(10L).getPath()).isEqualTo("/dd-20/dd-10");
		assertThat(orgUnits.byDing(11L).getPath()).isEqualTo("/dd-20/dd-10/dd-11");
		assertThat(orgUnits.byDing(11L).getDepth()).isEqualTo(2);
		OrgUnit child = orgUnits.rows.get(manualChild.getId());
		assertThat(child.getPath()).isEqualTo("/dd-20/dd-10/rd-manual");
		assertThat(child.getDepth()).isEqualTo(2);
		assertThat(child.getDingDeptId()).isNull();

		// 再跑一次不应再有写入
		int writes = orgUnits.writes;
		service.map(moved.build(), "demo");
		assertThat(orgUnits.writes).isEqualTo(writes);
	}

	@Test
	void missingDeptIsSoftDisabledNeverDeleted() {
		service.map(baseTree().build(), "demo");
		UUID salesId = orgUnits.byDing(20L).getId();

		SnapshotBuilder without = new SnapshotBuilder()
				.dept(dept(1L, null, "Demo"))
				.dept(dept(10L, 1L, "研发部"))
				.dept(dept(11L, 10L, "后端组"));
		DingTalkOrgFormalMappingService.MappingStats stats = service.map(without.build(), "demo");

		assertThat(stats.unitsDisabled()).isEqualTo(1);
		assertThat(orgUnits.rows.get(salesId).getStatus()).isEqualTo("DISABLED");
		assertThat(orgUnits.rows).containsKey(salesId);
	}

	@Test
	void onlyRootSnapshotDoesNotDisableEverything() {
		service.map(baseTree().build(), "demo");

		DingTalkOrgFormalMappingService.MappingStats stats =
				service.map(new SnapshotBuilder().dept(dept(1L, null, "Demo")).build(), "demo");

		assertThat(stats.unitsDisabled()).isZero();
		assertThat(orgUnits.rows.values()).allMatch(u -> "ACTIVE".equals(u.getStatus()));
	}

	@Test
	void sameNameManualUnitIsOnlySuggestedNeverAutoLinked() {
		OrgUnit ai = manualUnit("ai", "AI创新产品部");
		UUID manualLeader = iamUser("lead@example.com", true).getId();
		ai.setLeaderUserId(manualLeader);
		User member = iamUser("m@example.com", true);
		SnapshotBuilder b = baseTree()
				.dept(dept(30L, 1L, "AI创新产品部"))
				.dept(dept(31L, 30L, "AI产品组"))
				.user(dingUser("um", null, "m@example.com"), 30L);

		DingTalkOrgFormalMappingService.MappingStats first = service.map(b.build(), "demo");
		DingTalkOrgFormalMappingService.MappingStats second = service.map(b.build(), "demo");

		// 只提示，不写 ding_dept_id；每次同步都会提示，直到人工绑定
		assertThat(first.linkSuggestions()).singleElement().asString()
				.contains("/ai").contains(ai.getId().toString()).contains("30").contains("AI创新产品部");
		assertThat(second.linkSuggestions()).hasSize(1);
		assertThat(orgUnits.dingDeptIdWrites).isZero();
		OrgUnit manual = orgUnits.rows.get(ai.getId());
		assertThat(manual.getDingDeptId()).isNull();
		assertThat(manual.getCode()).isEqualTo("ai");
		assertThat(manual.getPath()).isEqualTo("/ai");
		assertThat(manual.getParentId()).isNull();
		assertThat(manual.getLeaderUserId()).isEqualTo(manualLeader);
		assertThat(orgUnits.genericUpdates).doesNotContain(ai.getId());
		// 钉钉部门照常建成托管部门（两次同步不重复建）
		assertThat(orgUnits.rows.values().stream().filter(u -> Objects.equals(u.getDingDeptId(), 30L))).hasSize(1);
		OrgUnit managed = orgUnits.byDing(30L);
		assertThat(managed.getCode()).isEqualTo("dd-30");
		assertThat(managed.getPath()).isEqualTo("/dd-30");
		assertThat(orgUnits.byDing(31L).getParentId()).isEqualTo(managed.getId());
		assertThat(orgUnits.byDing(31L).getPath()).isEqualTo("/dd-30/dd-31");
		// 成员进托管部门，不进手工部门
		assertThat(memberships.has(member.getId(), managed.getId())).isTrue();
		assertThat(memberships.has(member.getId(), ai.getId())).isFalse();
	}

	@Test
	void alreadyLinkedManualUnitKeepsLegacyBehaviour() {
		// 旧版本按名字关联过（或人工绑定）的手工部门：保留关联，不改结构，负责人只在为空时补
		OrgUnit ai = manualUnit("ai", "AI创新产品部");
		ai.setDingDeptId(30L);
		User boss = iamUser("boss@example.com", true);
		SnapshotBuilder b = baseTree().dept(dept(30L, 1L, "AI创新产品部")).dept(dept(31L, 30L, "AI产品组"))
				.user(dingUser("uboss", null, "boss@example.com"), 30L)
				.leaders(30L, "uboss");

		DingTalkOrgFormalMappingService.MappingStats stats = service.map(b.build(), "demo");

		assertThat(stats.linkSuggestions()).isEmpty();
		OrgUnit after = orgUnits.rows.get(ai.getId());
		assertThat(after.getDingDeptId()).isEqualTo(30L);
		assertThat(after.getPath()).isEqualTo("/ai");
		assertThat(after.getLeaderUserId()).isEqualTo(boss.getId());
		assertThat(orgUnits.genericUpdates).doesNotContain(ai.getId());
		assertThat(orgUnits.byDing(31L).getPath()).isEqualTo("/ai/dd-31");
		assertThat(memberships.has(boss.getId(), ai.getId())).isTrue();

		service.map(baseTree().build(), "demo");
		assertThat(orgUnits.rows.get(ai.getId()).getStatus()).isEqualTo("ACTIVE");
	}

	@Test
	void ambiguousSameNameIsSuggestedForEachManualUnitAndNothingIsLinked() {
		OrgUnit ai = manualUnit("ai", "AI创新产品部");
		OrgUnit ai2 = manualUnit("ai2", "AI创新产品部");
		SnapshotBuilder b = baseTree().dept(dept(30L, 1L, "AI创新产品部")).dept(dept(31L, 30L, "AI产品组"));

		DingTalkOrgFormalMappingService.MappingStats stats = service.map(b.build(), "demo");

		assertThat(stats.linkSuggestions()).hasSize(2);
		assertThat(stats.unitsSkipped()).isZero();
		assertThat(orgUnits.rows.get(ai.getId()).getDingDeptId()).isNull();
		assertThat(orgUnits.rows.get(ai2.getId()).getDingDeptId()).isNull();
		assertThat(orgUnits.byDing(30L).getCode()).isEqualTo("dd-30");
		assertThat(orgUnits.byDing(31L)).isNotNull();
	}

	@Test
	void sameNameInDingTalkTwiceIsSuggestedTwiceAndBothAreCreated() {
		OrgUnit ai = manualUnit("ai", "AI创新产品部");
		SnapshotBuilder b = baseTree().dept(dept(30L, 1L, "AI创新产品部")).dept(dept(40L, 10L, "AI创新产品部"));

		DingTalkOrgFormalMappingService.MappingStats stats = service.map(b.build(), "demo");

		assertThat(stats.linkSuggestions()).hasSize(2);
		assertThat(orgUnits.rows.get(ai.getId()).getDingDeptId()).isNull();
		assertThat(orgUnits.byDing(30L).getCode()).isEqualTo("dd-30");
		assertThat(orgUnits.byDing(40L).getPath()).isEqualTo("/dd-10/dd-40");
	}

	@Test
	void matchesUsersByFederatedIdentityThenEmailThenOrgEmailAndNeverCreatesUsers() {
		User byUnion = iamUser("union-user@example.com", true);
		User byEmail = iamUser("e@example.com", true);
		User byOrgEmail = iamUser("org@corp.com", true);
		FederatedIdentity fi = new FederatedIdentity();
		fi.setUserId(byUnion.getId());
		when(federatedIdentityMapper.findByProviderAndSubject("DINGTALK", "union-1")).thenReturn(fi);
		DingTalkOrgUserInfo withOrgEmail = dingUser("u3", null, null);
		withOrgEmail.setOrgEmail("ORG@corp.com");
		SnapshotBuilder b = baseTree()
				.user(dingUser("u1", "union-1", "other@example.com"), 10L)
				.user(dingUser("u2", "union-x", "E@example.com"), 10L, 20L)
				.user(withOrgEmail, 11L)
				.user(dingUser("u4", null, "nobody@example.com"), 10L);

		DingTalkOrgFormalMappingService.MappingStats stats = service.map(b.build(), "demo");

		assertThat(stats.usersMatched()).isEqualTo(3);
		assertThat(stats.usersUnmatched()).isEqualTo(1);
		assertThat(memberships.has(byUnion.getId(), orgUnits.byDing(10L).getId())).isTrue();
		assertThat(memberships.has(byEmail.getId(), orgUnits.byDing(10L).getId())).isTrue();
		assertThat(memberships.has(byEmail.getId(), orgUnits.byDing(20L).getId())).isTrue();
		assertThat(memberships.has(byOrgEmail.getId(), orgUnits.byDing(11L).getId())).isTrue();
		assertThat(memberships.rows).hasSize(4);
		verify(userMapper, never()).insert(any());
		verify(tenantMembershipMapper, never()).insert(any());
	}

	@Test
	void firstMembershipBecomesPrimaryOnlyWhenUserHasNoPrimary() {
		User u = iamUser("e@example.com", true);
		service.map(baseTree().user(dingUser("u2", null, "e@example.com"), 20L, 10L).build(), "demo");

		assertThat(memberships.get(u.getId(), orgUnits.byDing(20L).getId()).getIsPrimary()).isTrue();
		assertThat(memberships.get(u.getId(), orgUnits.byDing(10L).getId()).getIsPrimary()).isFalse();
	}

	@Test
	void skipsUsersNotInTenantDisabledOrAmbiguous() {
		iamUser("outsider@example.com", false);
		User disabled = iamUser("off@example.com", true);
		disabled.setStatus("DISABLED");
		when(userMapper.findByEmail("dup@example.com"))
				.thenThrow(new AmbiguousEmailException("dup@example.com", List.of(new User(), new User())));
		SnapshotBuilder b = baseTree()
				.user(dingUser("u1", null, "outsider@example.com"), 10L)
				.user(dingUser("u2", null, "off@example.com"), 10L)
				.user(dingUser("u3", null, "dup@example.com"), 10L)
				.leaders(10L, "u1", "u2", "u3");

		DingTalkOrgFormalMappingService.MappingStats stats = service.map(b.build(), "demo");

		assertThat(stats.usersMatched()).isZero();
		assertThat(memberships.rows).isEmpty();
		assertThat(orgUnits.byDing(10L).getLeaderUserId()).isNull();
	}

	@Test
	void leaderIsFirstMatchedManagerAndUnmatchedKeepsExisting() {
		iamUser("m2@example.com", true);
		User m3 = iamUser("m3@example.com", true);
		SnapshotBuilder b = baseTree()
				.user(dingUser("m1", null, "no-account@example.com"), 10L)
				.user(dingUser("m3", null, "m3@example.com"), 10L)
				.user(dingUser("m2", null, "m2@example.com"), 10L)
				.leaders(10L, "m1", "m3", "m2");

		service.map(b.build(), "demo");
		assertThat(orgUnits.byDing(10L).getLeaderUserId()).isEqualTo(m3.getId());

		// 钉钉主管都匹配不上 IAM 用户时，保留现有负责人
		service.map(baseTree().leaders(10L, "m1").build(), "demo");
		assertThat(orgUnits.byDing(10L).getLeaderUserId()).isEqualTo(m3.getId());
	}

	@Test
	void removesStaleMembershipOnlyFromManagedUnits() {
		OrgUnit manual = manualUnit("ops", "运营手工组");
		User u = iamUser("e@example.com", true);
		memberships.insert(membership(u.getId(), manual.getId(), false));
		service.map(baseTree().user(dingUser("u", null, "e@example.com"), 10L, 20L).build(), "demo");
		assertThat(memberships.has(u.getId(), orgUnits.byDing(20L).getId())).isTrue();

		DingTalkOrgFormalMappingService.MappingStats stats =
				service.map(baseTree().user(dingUser("u", null, "e@example.com"), 10L).build(), "demo");

		assertThat(stats.membershipsRemoved()).isEqualTo(1);
		assertThat(memberships.has(u.getId(), orgUnits.byDing(20L).getId())).isFalse();
		assertThat(memberships.has(u.getId(), orgUnits.byDing(10L).getId())).isTrue();
		assertThat(memberships.has(u.getId(), manual.getId())).isTrue();
	}

	@Test
	void doesNotTouchUnlinkedManualUnitsWithDifferentNames() {
		OrgUnit manual = manualUnit("hr", "人事部");
		service.map(baseTree().build(), "demo");

		OrgUnit after = orgUnits.rows.get(manual.getId());
		assertThat(after.getDingDeptId()).isNull();
		assertThat(after.getStatus()).isEqualTo("ACTIVE");
		assertThat(orgUnits.genericUpdates).doesNotContain(manual.getId());
	}

	@Test
	void protectedImportedUnitIsNeverRenamedMovedOrGivenMembersOrLeader() {
		// 管理台导入并改名的部门：自动同步完全不碰（名称/层级/成员/负责人），钉钉变化只走「待确认变更」
		OrgUnit imported = manualUnit("dti-10", "测试环境-研发部");
		imported.setDingDeptId(10L);
		User member = iamUser("dev@example.com", true);
		service.setProtection(tenantId -> Set.of(imported.getId()));
		SnapshotBuilder b = baseTree()
				.user(dingUser("udev", null, "dev@example.com"), 10L)
				.leaders(10L, "udev");

		DingTalkOrgFormalMappingService.MappingStats stats = service.map(b.build(), "demo");

		OrgUnit after = orgUnits.rows.get(imported.getId());
		assertThat(after.getName()).isEqualTo("测试环境-研发部");
		assertThat(after.getPath()).isEqualTo("/dti-10");
		assertThat(after.getLeaderUserId()).isNull();
		assertThat(orgUnits.genericUpdates).doesNotContain(imported.getId());
		assertThat(memberships.has(member.getId(), imported.getId())).isFalse();
		assertThat(stats.leadersSet()).isZero();
		// 钉钉子部门照旧建成托管部门，挂在导入部门下（与已关联手工部门的旧行为一致）
		assertThat(orgUnits.byDing(11L).getPath()).isEqualTo("/dti-10/dd-11");
	}

	@Test
	void protectedManagedUnitIsNotUpdatedOrDisabledAndMembershipsAreKept() {
		service.map(baseTree().build(), "demo");
		OrgUnit sales = orgUnits.byDing(20L);
		User u = iamUser("s@example.com", true);
		memberships.insert(membership(u.getId(), sales.getId(), false));
		service.setProtection(tenantId -> Set.of(sales.getId()));
		orgUnits.genericUpdates.clear();

		// 钉钉里销售部消失、此人也不在销售部了：受保护时既不停用部门，也不移除成员
		SnapshotBuilder b = new SnapshotBuilder()
				.dept(dept(1L, null, "Demo"))
				.dept(dept(10L, 1L, "研发部"))
				.dept(dept(11L, 10L, "后端组"))
				.user(dingUser("us", null, "s@example.com"), 10L);
		DingTalkOrgFormalMappingService.MappingStats stats = service.map(b.build(), "demo");

		assertThat(orgUnits.rows.get(sales.getId()).getStatus()).isEqualTo("ACTIVE");
		assertThat(stats.unitsDisabled()).isZero();
		assertThat(memberships.has(u.getId(), sales.getId())).isTrue();
		assertThat(memberships.has(u.getId(), orgUnits.byDing(10L).getId())).isTrue();
	}

	/** 建议 4：正式映射与管理台导入 / 处理变更共用导入锁（先拿锁再读 org_units）；没装导入功能时不拿锁。 */
	@Test
	void formalMappingTakesImportLockWhenImportFeatureIsPresent() {
		com.iam.config.PostgresAdvisoryLock lock = org.mockito.Mockito.mock(com.iam.config.PostgresAdvisoryLock.class);
		service.setAdvisoryLock(lock);
		service.map(baseTree().build(), "demo");
		org.mockito.Mockito.verify(lock, org.mockito.Mockito.never()).lockXact(org.mockito.ArgumentMatchers.anyLong(),
				org.mockito.ArgumentMatchers.anyLong());

		service.setProtection(tenantId -> Set.of());
		service.map(baseTree().build(), "demo");
		org.mockito.Mockito.verify(lock).lockXact(com.iam.config.PostgresAdvisoryLock.LOCK_DINGTALK_ORG_IMPORT,
				DingTalkOrgFormalMappingService.IMPORT_LOCK_WAIT_MS);
	}

	@Test
	void formalMappingFailsCleanlyWhenImportLockTimesOut() {
		com.iam.config.PostgresAdvisoryLock lock = org.mockito.Mockito.mock(com.iam.config.PostgresAdvisoryLock.class);
		org.mockito.Mockito.doThrow(new org.springframework.dao.CannotAcquireLockException("lock timeout"))
				.when(lock).lockXact(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyLong());
		service.setAdvisoryLock(lock);
		service.setProtection(tenantId -> Set.of());
		int before = orgUnits.rows.size();
		assertThatThrownBy(() -> service.map(baseTree().build(), "demo"))
				.isInstanceOf(BusinessException.class).hasMessageContaining("获取导入锁");
		assertThat(orgUnits.rows).hasSize(before);
	}

	@Test
	void withoutProtectionBeanBehaviourIsUnchanged() {
		OrgUnit linked = manualUnit("ai", "AI创新产品部");
		linked.setDingDeptId(10L);
		User boss = iamUser("b@example.com", true);
		service.map(baseTree().user(dingUser("ub", null, "b@example.com"), 10L).leaders(10L, "ub").build(), "demo");
		assertThat(memberships.has(boss.getId(), linked.getId())).isTrue();
		assertThat(orgUnits.rows.get(linked.getId()).getLeaderUserId()).isEqualTo(boss.getId());
	}

	@Test
	void missingTenantFails() {
		when(tenantMapper.findByCode("nope")).thenReturn(null);
		assertThatThrownBy(() -> service.map(baseTree().build(), "nope"))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("nope");
	}

	@Test
	void isManagedOnlyForSyncCreatedCode() {
		OrgUnit u = new OrgUnit();
		u.setCode("dd-10");
		u.setDingDeptId(10L);
		assertThat(DingTalkOrgFormalMappingService.isManaged(u)).isTrue();
		u.setCode("ai");
		assertThat(DingTalkOrgFormalMappingService.isManaged(u)).isFalse();
		u.setCode("dd-10");
		u.setDingDeptId(null);
		assertThat(DingTalkOrgFormalMappingService.isManaged(u)).isFalse();
	}

	private static UserOrgMembership membership(UUID userId, UUID unitId, boolean primary) {
		UserOrgMembership m = new UserOrgMembership();
		m.setTenantId(TENANT_ID);
		m.setUserId(userId);
		m.setOrgUnitId(unitId);
		m.setIsPrimary(primary);
		return m;
	}

	// ------------------------------------------------------------------ in-memory fakes

	private static OrgUnit copyUnit(OrgUnit s) {
		OrgUnit c = new OrgUnit();
		c.setId(s.getId());
		c.setTenantId(s.getTenantId());
		c.setParentId(s.getParentId());
		c.setCode(s.getCode());
		c.setName(s.getName());
		c.setPath(s.getPath());
		c.setDepth(s.getDepth());
		c.setSortOrder(s.getSortOrder());
		c.setLeaderUserId(s.getLeaderUserId());
		c.setDingDeptId(s.getDingDeptId());
		c.setStatus(s.getStatus());
		return c;
	}

	private static final class FakeOrgUnitMapper implements OrgUnitMapper {
		final Map<UUID, OrgUnit> rows = new LinkedHashMap<>();
		final List<UUID> genericUpdates = new ArrayList<>();
		int writes;
		int dingDeptIdWrites;

		OrgUnit byDing(long dingDeptId) {
			return rows.values().stream().filter(u -> Objects.equals(u.getDingDeptId(), dingDeptId))
					.findFirst().orElse(null);
		}

		@Override
		public OrgUnit findById(UUID id) {
			OrgUnit u = rows.get(id);
			return u == null ? null : copyUnit(u);
		}

		@Override
		public OrgUnit findByTenantIdAndCode(UUID tenantId, String code) {
			return rows.values().stream().filter(u -> u.getTenantId().equals(tenantId) && u.getCode().equals(code))
					.findFirst().map(DingTalkOrgFormalMappingServiceTest::copyUnit).orElse(null);
		}

		@Override
		public List<OrgUnit> findByTenantId(UUID tenantId) {
			return rows.values().stream().filter(u -> u.getTenantId().equals(tenantId))
					.map(DingTalkOrgFormalMappingServiceTest::copyUnit).toList();
		}

		@Override
		public OrgUnit findByDingDeptId(Long dingDeptId) {
			OrgUnit u = byDing(dingDeptId);
			return u == null ? null : copyUnit(u);
		}

		@Override
		public List<OrgUnit> findByPathLike(UUID tenantId, String pathPattern) {
			throw new UnsupportedOperationException();
		}

		@Override
		public int rebasePathPrefix(UUID tenantId, String pathPattern, String oldPath, String newPath, int depthDelta) {
			// 测试里的 path 不含 % _ \，按前缀模拟 LIKE oldPath/%
			String prefix = oldPath + "/";
			int n = 0;
			for (OrgUnit u : rows.values()) {
				if (u.getTenantId().equals(tenantId) && u.getPath().startsWith(prefix)) {
					u.setPath(newPath + u.getPath().substring(oldPath.length()));
					u.setDepth(u.getDepth() + depthDelta);
					n++;
				}
			}
			if (n > 0) {
				writes++;
			}
			return n;
		}

		@Override
		public int insert(OrgUnit orgUnit) {
			writes++;
			rows.put(orgUnit.getId(), copyUnit(orgUnit));
			return 1;
		}

		@Override
		public int update(OrgUnit orgUnit) {
			writes++;
			genericUpdates.add(orgUnit.getId());
			OrgUnit existing = rows.get(orgUnit.getId());
			OrgUnit c = copyUnit(orgUnit);
			// 通用 update 不写 ding_dept_id，与 XML 一致
			c.setDingDeptId(existing.getDingDeptId());
			rows.put(c.getId(), c);
			return 1;
		}

		@Override
		public int updateDingDeptId(UUID id, Long dingDeptId) {
			writes++;
			dingDeptIdWrites++;
			rows.get(id).setDingDeptId(dingDeptId);
			return 1;
		}

		@Override
		public int updateLeaderUserId(UUID id, UUID leaderUserId) {
			writes++;
			rows.get(id).setLeaderUserId(leaderUserId);
			return 1;
		}

		@Override
		public int updateStatus(UUID id, String status) {
			writes++;
			rows.get(id).setStatus(status);
			return 1;
		}
	}

	private static final class FakeMembershipMapper implements UserOrgMembershipMapper {
		final List<UserOrgMembership> rows = new ArrayList<>();

		UserOrgMembership get(UUID userId, UUID unitId) {
			return rows.stream().filter(m -> m.getUserId().equals(userId) && m.getOrgUnitId().equals(unitId))
					.findFirst().orElse(null);
		}

		boolean has(UUID userId, UUID unitId) {
			return get(userId, unitId) != null;
		}

		@Override
		public List<UserOrgMembership> findByTenantIdAndUserId(UUID tenantId, UUID userId) {
			return rows.stream().filter(m -> m.getTenantId().equals(tenantId) && m.getUserId().equals(userId)).toList();
		}

		@Override
		public List<UserOrgMembership> findByOrgUnitId(UUID orgUnitId) {
			return rows.stream().filter(m -> m.getOrgUnitId().equals(orgUnitId)).toList();
		}

		@Override
		public List<com.iam.domain.UserOrgUnitView> findOrgUnitViewsByUserIds(UUID tenantId, List<UUID> userIds) {
			throw new UnsupportedOperationException();
		}

		@Override
		public List<com.iam.domain.OrgUnitMemberCount> countMembersByTenant(UUID tenantId) {
			throw new UnsupportedOperationException();
		}

		@Override
		public List<UUID> findOrgUnitIdsWithActiveDirectMembers(UUID tenantId, UUID appId) {
			throw new UnsupportedOperationException();
		}

		@Override
		public int insert(UserOrgMembership membership) {
			rows.add(membership);
			return 1;
		}

		@Override
		public int insertIfAbsent(UserOrgMembership membership) {
			if (has(membership.getUserId(), membership.getOrgUnitId())) {
				return 0;
			}
			rows.add(membership);
			return 1;
		}

		@Override
		public int delete(UUID tenantId, UUID userId, UUID orgUnitId) {
			return rows.removeIf(m -> m.getTenantId().equals(tenantId) && m.getUserId().equals(userId)
					&& m.getOrgUnitId().equals(orgUnitId)) ? 1 : 0;
		}
	}
}
