package com.iam.service;

import com.iam.client.DingTalkClient;
import com.iam.client.dingtalk.DingTalkDeptInfo;
import com.iam.client.dingtalk.DingTalkOrgUserInfo;
import com.iam.client.dingtalk.DingTalkUserListPage;
import com.iam.common.BusinessException;
import com.iam.config.DingTalkProperties;
import com.iam.domain.DingTalkDepartment;
import com.iam.domain.DingTalkOrgSyncRun;
import com.iam.domain.DingTalkUser;
import com.iam.domain.DingTalkUserDepartment;
import com.iam.dto.DingTalkDepartmentUpdate;
import com.iam.dto.DingTalkOrgSyncRunResponse;
import com.iam.mapper.DingTalkDepartmentMapper;
import com.iam.mapper.DingTalkOrgSyncRunMapper;
import com.iam.mapper.DingTalkUserDepartmentMapper;
import com.iam.mapper.DingTalkUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DingTalkOrgSyncServiceTest {

	@Mock
	private DingTalkProperties properties;
	@Mock
	private DingTalkClient dingTalkClient;
	@Mock
	private DingTalkDepartmentMapper departmentMapper;
	@Mock
	private DingTalkUserMapper userMapper;
	@Mock
	private DingTalkUserDepartmentMapper userDepartmentMapper;
	@Mock
	private DingTalkOrgSyncRunMapper syncRunMapper;
	@Mock
	private DingTalkOrgFormalMappingService formalMappingService;

	private DingTalkOrgSyncService service;

	@BeforeEach
	void setUp() {
		service = new DingTalkOrgSyncService(
				properties, dingTalkClient, departmentMapper, userMapper, userDepartmentMapper, syncRunMapper,
				formalMappingService);
	}

	@Test
	void scheduledSync_skipsWhenNotConfigured() {
		when(properties.isOrgSyncConfigured()).thenReturn(false);

		service.scheduledSync();

		verify(syncRunMapper, never()).insert(any());
	}

	@Test
	void syncManual_throwsWhenNotConfigured() {
		when(properties.isOrgSyncConfigured()).thenReturn(false);

		assertThatThrownBy(() -> service.syncManual())
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("未启用或未配置");
	}

	@Test
	void latestRun_returnsNullOrMappedResponse() {
		when(syncRunMapper.findLatest()).thenReturn(null);
		assertThat(service.latestRun()).isNull();

		DingTalkOrgSyncRun run = new DingTalkOrgSyncRun();
		run.setId(UUID.randomUUID());
		run.setTriggerType("MANUAL");
		run.setStatus("SUCCESS");
		run.setDeptUpserted(2);
		run.setUserUpserted(5);
		when(syncRunMapper.findLatest()).thenReturn(run);

		DingTalkOrgSyncRunResponse resp = service.latestRun();
		assertThat(resp).isNotNull();
		assertThat(resp.getStatus()).isEqualTo("SUCCESS");
		assertThat(resp.getDeptUpserted()).isEqualTo(2);
		assertThat(resp.getUserUpserted()).isEqualTo(5);
	}

	@Test
	void syncManual_fullBfsUpsertsDepartmentsAndUsersAndDisablesMissing() {
		when(properties.isOrgSyncConfigured()).thenReturn(true);
		when(properties.getOrgSyncUserPageSize()).thenReturn(50);
		when(syncRunMapper.findLatestRunning()).thenReturn(null);

		DingTalkDeptInfo root = new DingTalkDeptInfo();
		root.setDeptId(1L);
		root.setName("根部门");
		root.setOrder(1);
		DingTalkDeptInfo child = new DingTalkDeptInfo();
		child.setDeptId(10L);
		child.setName("研发部");
		child.setParentId(1L);
		child.setOrder(2);
		when(dingTalkClient.getDepartment(eq(1L), any(), any())).thenReturn(root);
		when(dingTalkClient.listSubDepartments(eq(1L), any(), any())).thenReturn(List.of(child));
		when(dingTalkClient.listSubDepartments(eq(10L), any(), any())).thenReturn(List.of());

		DingTalkOrgUserInfo u1 = new DingTalkOrgUserInfo();
		u1.setUserid("u-1");
		u1.setName("张三");
		u1.setMobile("13800000001");
		u1.setDeptIdList(List.of(1L, 10L));
		u1.setLeaderDeptIdList(List.of(10L));

		DingTalkUserListPage pageResult = new DingTalkUserListPage();
		pageResult.setUsers(List.of(u1));
		pageResult.setHasMore(false);
		pageResult.setNextCursor(0L);
		when(dingTalkClient.listUsersByDept(eq(1L), eq(0L), anyInt(), any(), any())).thenReturn(pageResult);
		when(dingTalkClient.listUsersByDept(eq(10L), eq(0L), anyInt(), any(), any())).thenReturn(pageResult);

		// root 新建，child 已存在走更新
		when(departmentMapper.selectByQuery(any())).thenReturn(List.of())
				.thenReturn(List.of(new DingTalkDepartment()));
		when(departmentMapper.disableMissing(anyList(), anyString())).thenReturn(1);

		// 用户首次新建
		when(userMapper.selectByQuery(any())).thenReturn(List.of());
		when(userMapper.disableMissing(anyList(), anyString())).thenReturn(2);

		DingTalkOrgSyncRunResponse resp = service.syncManual();

		assertThat(resp.getStatus()).isEqualTo("SUCCESS");
		assertThat(resp.getDeptUpserted()).isEqualTo(2);
		assertThat(resp.getUserUpserted()).isEqualTo(1);
		assertThat(resp.getDeptDisabled()).isEqualTo(1);
		assertThat(resp.getUserDisabled()).isEqualTo(2);

		verify(departmentMapper).insert(any());
		verify(departmentMapper).updateByQuery(any());
		verify(userMapper).insert(any(DingTalkUser.class));
		verify(userDepartmentMapper).deleteMissingForUser(eq("u-1"), anyList());
	}

	@Test
	void sync_skipsWhenActiveRunningRunExists() {
		DingTalkOrgSyncRun active = new DingTalkOrgSyncRun();
		active.setId(UUID.randomUUID());
		active.setStatus("RUNNING");
		active.setStartedAt(OffsetDateTime.now());
		when(properties.getOrgSyncStaleRunningMinutes()).thenReturn(60);
		when(syncRunMapper.findLatestRunning()).thenReturn(active);

		DingTalkOrgSyncRun result = service.sync("SCHEDULED");

		assertThat(result.getStatus()).isEqualTo("SKIPPED");
		assertThat(result.getErrorMessage()).contains("已有同步任务进行中");
	}

	@Test
	void sync_convertsDuplicateKeyExceptionFromAnotherReplicaIntoSkipped() {
		when(syncRunMapper.findLatestRunning()).thenReturn(null);
		when(syncRunMapper.insert(any()))
				.thenThrow(new DuplicateKeyException("uk_dingtalk_org_sync_runs_single_running"))
				.thenReturn(1);

		DingTalkOrgSyncRun result = service.sync("SCHEDULED");

		assertThat(result.getStatus()).isEqualTo("SKIPPED");
		assertThat(result.getErrorMessage()).contains("另一副本已抢先启动");
	}

	@Test
	void sync_marksRunFailedWhenClientThrows() {
		when(syncRunMapper.findLatestRunning()).thenReturn(null);
		when(dingTalkClient.getDepartment(eq(1L), any(), any())).thenThrow(new RuntimeException("dingtalk down"));

		assertThatThrownBy(() -> service.sync("MANUAL"))
				.isInstanceOf(RuntimeException.class)
				.hasMessageContaining("dingtalk down");

		ArgumentCaptor<DingTalkOrgSyncRun> captor = ArgumentCaptor.forClass(DingTalkOrgSyncRun.class);
		verify(syncRunMapper).update(captor.capture());
		assertThat(captor.getValue().getStatus()).isEqualTo("FAILED");
		assertThat(captor.getValue().getErrorMessage()).contains("dingtalk down");
	}

	// ---------------------------------------------------------------- 主管 / 正式表映射

	private static DingTalkDeptInfo dept(long id, Long parentId, String name) {
		DingTalkDeptInfo d = new DingTalkDeptInfo();
		d.setDeptId(id);
		d.setParentId(parentId);
		d.setName(name);
		d.setOrder(0);
		return d;
	}

	private static DingTalkOrgUserInfo user(String userid, List<Long> deptIds) {
		DingTalkOrgUserInfo u = new DingTalkOrgUserInfo();
		u.setUserid(userid);
		u.setName("name-" + userid);
		u.setDeptIdList(deptIds);
		return u;
	}

	private static DingTalkUserListPage page(DingTalkOrgUserInfo... users) {
		DingTalkUserListPage p = new DingTalkUserListPage();
		p.setUsers(List.of(users));
		p.setHasMore(false);
		return p;
	}

	/** 根部门 1 + 子部门 10、20；userA 在 10、20，userB 在 10，userC 在 20。 */
	private void stubTree() {
		when(properties.getOrgSyncUserPageSize()).thenReturn(100);
		when(syncRunMapper.findLatestRunning()).thenReturn(null);
		DingTalkDeptInfo root = dept(1L, null, "根部门");
		when(dingTalkClient.getDepartment(eq(1L), any(), any())).thenReturn(root);
		when(dingTalkClient.listSubDepartments(eq(1L), any(), any()))
				.thenReturn(List.of(dept(10L, 1L, "研发部"), dept(20L, 1L, "销售部")));
		when(dingTalkClient.listSubDepartments(eq(10L), any(), any())).thenReturn(List.of());
		when(dingTalkClient.listSubDepartments(eq(20L), any(), any())).thenReturn(List.of());
		when(dingTalkClient.listUsersByDept(eq(1L), anyLong(), anyInt(), any(), any())).thenReturn(page());
		when(departmentMapper.selectByQuery(any())).thenReturn(List.of());
		lenient().when(userMapper.selectByQuery(any())).thenReturn(List.of());
	}

	private Map<Long, Boolean> leaderFlagsOf(String userid) {
		ArgumentCaptor<DingTalkUserDepartment> captor = ArgumentCaptor.forClass(DingTalkUserDepartment.class);
		verify(userDepartmentMapper, atLeastOnce()).upsert(captor.capture());
		return captor.getAllValues().stream()
				.filter(r -> userid.equals(r.getDingUserid()))
				.collect(Collectors.toMap(DingTalkUserDepartment::getDingDeptId, DingTalkUserDepartment::getIsLeader));
	}

	@Test
	void sync_leadersComeOnlyFromUserListAndNoPerDeptDepartmentGet() {
		stubTree();
		DingTalkOrgUserInfo a = user("userA", List.of(10L, 20L));
		DingTalkOrgUserInfo b = user("userB", List.of(10L));
		b.setLeader(true);
		when(dingTalkClient.listUsersByDept(eq(10L), anyLong(), anyInt(), any(), any())).thenReturn(page(a, b));
		when(dingTalkClient.listUsersByDept(eq(20L), anyLong(), anyInt(), any(), any())).thenReturn(page(a));

		DingTalkOrgSyncRun run = service.sync("MANUAL");

		assertThat(run.getStatus()).isEqualTo("SUCCESS");
		assertThat(run.getErrorMessage()).isNull();
		assertThat(leaderFlagsOf("userB")).containsEntry(10L, true);
		assertThat(leaderFlagsOf("userA")).containsEntry(10L, false).containsEntry(20L, false);
		// 只有根部门调一次 department/get，子部门不再逐个调
		verify(dingTalkClient, times(1)).getDepartment(anyLong(), any(), any());
		verify(dingTalkClient).getDepartment(eq(1L), any(), any());
		// manager_userids 由 user/list 的 leader 反推，写进镜像部门表；无主管写 []
		ArgumentCaptor<com.iam.domain.DingTalkDepartment> rows = ArgumentCaptor.forClass(com.iam.domain.DingTalkDepartment.class);
		verify(departmentMapper, times(3)).insert(rows.capture());
		Map<Long, String> managers = new java.util.HashMap<>();
		rows.getAllValues().forEach(r -> managers.put(r.getDingDeptId(), r.getManagerUserids()));
		assertThat(managers).containsEntry(1L, "[]").containsEntry(10L, "[\"userB\"]").containsEntry(20L, "[]");
		verify(formalMappingService, never()).map(any(), any());
	}

	@Test
	void sync_isLeaderFromUserListLeaderFlagOnlyForQueriedDept() {
		stubTree();
		DingTalkOrgUserInfo aIn10 = user("userA", List.of(10L, 20L));
		aIn10.setLeader(true);
		DingTalkOrgUserInfo aIn20 = user("userA", List.of(10L, 20L));
		aIn20.setLeader(false);
		when(dingTalkClient.listUsersByDept(eq(10L), anyLong(), anyInt(), any(), any())).thenReturn(page(aIn10));
		when(dingTalkClient.listUsersByDept(eq(20L), anyLong(), anyInt(), any(), any())).thenReturn(page(aIn20));

		service.sync("MANUAL");

		assertThat(leaderFlagsOf("userA")).containsEntry(10L, true).containsEntry(20L, false);
		// user/list 不返回 manager_userid：新建时为 null，且不为它额外调 user/get
		ArgumentCaptor<DingTalkUser> users = ArgumentCaptor.forClass(DingTalkUser.class);
		verify(userMapper).insert(users.capture());
		assertThat(users.getValue().getManagerUserid()).isNull();
	}

	@Test
	void sync_leaderInDeptStillCounts() {
		stubTree();
		DingTalkOrgUserInfo c = user("userC", List.of(20L));
		c.setLeaderDeptIdList(List.of(20L));
		when(dingTalkClient.listUsersByDept(eq(10L), anyLong(), anyInt(), any(), any())).thenReturn(page());
		when(dingTalkClient.listUsersByDept(eq(20L), anyLong(), anyInt(), any(), any())).thenReturn(page(c));

		service.sync("MANUAL");

		assertThat(leaderFlagsOf("userC")).containsEntry(20L, true);
	}

	@Test
	void sync_updateDoesNotClearManagerUseridMissingFromUserList() {
		stubTree();
		when(userMapper.selectByQuery(any())).thenReturn(List.of(new DingTalkUser()));
		when(dingTalkClient.listUsersByDept(eq(10L), anyLong(), anyInt(), any(), any()))
				.thenReturn(page(user("userA", List.of(10L))));
		when(dingTalkClient.listUsersByDept(eq(20L), anyLong(), anyInt(), any(), any())).thenReturn(page());

		service.sync("MANUAL");

		ArgumentCaptor<com.iam.dto.DingTalkUserUpdate> updates = ArgumentCaptor.forClass(com.iam.dto.DingTalkUserUpdate.class);
		verify(userMapper).updateByQuery(updates.capture());
		assertThat(updates.getValue().getManagerUserid()).isNull();
		assertThat(updates.getValue().isHasClearManagerUserid()).isFalse();
	}

	@Test
	void sync_updateWritesDerivedManagerList() {
		stubTree();
		when(departmentMapper.selectByQuery(any())).thenReturn(List.of(new com.iam.domain.DingTalkDepartment()));
		DingTalkOrgUserInfo c = user("userC", List.of(20L));
		c.setLeader(true);
		when(dingTalkClient.listUsersByDept(eq(10L), anyLong(), anyInt(), any(), any())).thenReturn(page());
		when(dingTalkClient.listUsersByDept(eq(20L), anyLong(), anyInt(), any(), any())).thenReturn(page(c));

		service.sync("MANUAL");

		ArgumentCaptor<DingTalkDepartmentUpdate> updates = ArgumentCaptor.forClass(DingTalkDepartmentUpdate.class);
		verify(departmentMapper, times(3)).updateByQuery(updates.capture());
		Map<Long, String> byDept = new java.util.HashMap<>();
		updates.getAllValues().forEach(u -> byDept.put(u.getDingDeptId(), u.getManagerUserids()));
		assertThat(byDept.get(10L)).isEqualTo("[]");
		assertThat(byDept.get(20L)).isEqualTo("[\"userC\"]");
		assertThat(byDept.get(1L)).isEqualTo("[]");
	}

	@Test
	void deriveDeptLeaders_keepsUserListOrderDedupesAndIgnoresUnknownDepts() {
		Map<String, java.util.Set<Long>> leaderOf = new java.util.LinkedHashMap<>();
		leaderOf.put("u2", java.util.Set.of(10L));
		leaderOf.put("u1", java.util.Set.of(10L, 99L));
		Map<Long, List<String>> result = DingTalkOrgSyncService.deriveDeptLeaders(
				new java.util.LinkedHashSet<>(List.of(1L, 10L)),
				new java.util.LinkedHashSet<>(List.of("u1", "u2", "u3")),
				leaderOf);

		assertThat(result.get(10L)).containsExactly("u1", "u2");
		assertThat(result.get(1L)).isEmpty();
		assertThat(result).doesNotContainKey(99L);
	}

	@Test
	void sync_formalMappingRunsWithSnapshotWhenEnabled() {
		stubTree();
		when(properties.isOrgSyncFormalMappingEnabled()).thenReturn(true);
		when(properties.getOrgSyncFormalTenantCode()).thenReturn("demo");
		DingTalkOrgUserInfo a = user("userA", List.of(10L));
		a.setLeader(true);
		DingTalkOrgUserInfo b = user("userB", List.of(10L));
		b.setLeader(true);
		DingTalkOrgUserInfo c = user("userC", List.of(20L));
		c.setLeader(true);
		when(dingTalkClient.listUsersByDept(eq(10L), anyLong(), anyInt(), any(), any())).thenReturn(page(b, a));
		when(dingTalkClient.listUsersByDept(eq(20L), anyLong(), anyInt(), any(), any())).thenReturn(page(c));

		DingTalkOrgSyncRun run = service.sync("SCHEDULED");

		assertThat(run.getStatus()).isEqualTo("SUCCESS");
		ArgumentCaptor<DingTalkOrgSnapshot> captor = ArgumentCaptor.forClass(DingTalkOrgSnapshot.class);
		verify(formalMappingService).map(captor.capture(), eq("demo"));
		DingTalkOrgSnapshot snap = captor.getValue();
		assertThat(snap.depts().keySet()).containsExactly(1L, 10L, 20L);
		assertThat(snap.users().keySet()).containsExactlyInAnyOrder("userA", "userB", "userC");
		// 顺序：员工在 user/list 中出现的顺序
		assertThat(snap.deptLeaderUserids().get(10L)).containsExactly("userB", "userA");
		assertThat(snap.deptLeaderUserids().get(20L)).containsExactly("userC");
		assertThat(snap.deptLeaderUserids().get(1L)).isEmpty();
		assertThat(new ArrayList<>(snap.userDeptIds().get("userA"))).containsExactly(10L);
	}

	@Test
	void sync_formalMappingLinkSuggestionsGoIntoRunSummary() {
		stubTree();
		when(properties.isOrgSyncFormalMappingEnabled()).thenReturn(true);
		when(properties.getOrgSyncFormalTenantCode()).thenReturn("demo");
		when(dingTalkClient.listUsersByDept(eq(10L), anyLong(), anyInt(), any(), any())).thenReturn(page());
		when(dingTalkClient.listUsersByDept(eq(20L), anyLong(), anyInt(), any(), any())).thenReturn(page());
		when(formalMappingService.map(any(), eq("demo"))).thenReturn(new DingTalkOrgFormalMappingService.MappingStats(
				0, 0, 0, 0, 0, 0, 0, 0, 0, List.of("/ai(id-1) ~ 钉钉 30 AI创新产品部")));

		DingTalkOrgSyncRun run = service.sync("MANUAL");

		assertThat(run.getStatus()).isEqualTo("SUCCESS");
		assertThat(run.getErrorMessage()).contains("建议关联").contains("1 个").contains("/ai(id-1) ~ 钉钉 30");
	}

	@Test
	void sync_formalMappingFailureKeepsMirrorSuccessAndRecordsReason() {
		stubTree();
		when(properties.isOrgSyncFormalMappingEnabled()).thenReturn(true);
		when(properties.getOrgSyncFormalTenantCode()).thenReturn("demo");
		when(dingTalkClient.listUsersByDept(eq(10L), anyLong(), anyInt(), any(), any())).thenReturn(page());
		when(dingTalkClient.listUsersByDept(eq(20L), anyLong(), anyInt(), any(), any())).thenReturn(page());
		when(formalMappingService.map(any(), eq("demo"))).thenThrow(new RuntimeException("db down"));

		DingTalkOrgSyncRun run = service.sync("MANUAL");

		assertThat(run.getStatus()).isEqualTo("SUCCESS");
		assertThat(run.getErrorMessage()).contains("正式表映射失败").contains("demo").contains("db down");
	}

	@Test
	void toJson_nullStaysNull() {
		assertThat(DingTalkOrgSyncService.toJson(null)).isNull();
		assertThat(DingTalkOrgSyncService.toJson(List.of("a", "b"))).isEqualTo("[\"a\",\"b\"]");
	}
}
