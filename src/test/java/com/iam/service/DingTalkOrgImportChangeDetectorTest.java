package com.iam.service;

import com.iam.config.PostgresAdvisoryLock;
import com.iam.domain.DingTalkMirrorDept;
import com.iam.domain.DingTalkMirrorMembership;
import com.iam.domain.DingTalkMirrorUser;
import com.iam.domain.DingTalkOrgImportMember;
import com.iam.domain.DingTalkOrgImportPendingChange;
import com.iam.domain.DingTalkOrgImportUnit;
import com.iam.mapper.DingTalkOrgImportMapper;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DingTalkOrgImportChangeDetectorTest {

	private static final UUID TENANT = UUID.randomUUID();

	private static DingTalkOrgImportUnit unit(long deptId, String dingName, Long parent) {
		DingTalkOrgImportUnit u = new DingTalkOrgImportUnit();
		u.setOrgUnitId(UUID.randomUUID());
		u.setTenantId(TENANT);
		u.setDingDeptId(deptId);
		u.setDingName(dingName);
		u.setDingParentDeptId(parent);
		u.setDingStatus("ACTIVE");
		u.setProtectedUnit(true);
		u.setOrgUnitName("测试环境-" + dingName);
		return u;
	}

	private static DingTalkMirrorDept dept(long id, Long parent, String name, String status) {
		DingTalkMirrorDept d = new DingTalkMirrorDept();
		d.setDingDeptId(id);
		d.setParentDingDeptId(parent);
		d.setName(name);
		d.setStatus(status);
		return d;
	}

	private static DingTalkOrgImportMember member(String userid, boolean included) {
		DingTalkOrgImportMember m = new DingTalkOrgImportMember();
		m.setDingUserid(userid);
		m.setIncluded(included);
		return m;
	}

	@Test
	void noChangeWhenDingTalkMatchesBaseline() {
		DingTalkOrgImportUnit u = unit(30, "AI创新部", 1L);
		List<DingTalkOrgImportPendingChange> out = DingTalkOrgImportChangeDetector.diff(u,
				Map.of(30L, dept(30, 1L, "AI创新部", "ACTIVE")), List.of("a", "b"),
				List.of(member("a", true), member("b", false)), Map.of());
		assertThat(out).isEmpty();
	}

	@Test
	void reportsRenameMoveJoinAndLeaveButNeverExcludedPeople() {
		DingTalkOrgImportUnit u = unit(30, "AI创新部", 1L);
		List<DingTalkOrgImportPendingChange> out = DingTalkOrgImportChangeDetector.diff(u,
				Map.of(30L, dept(30, 5L, "AI创新中心", "ACTIVE"), 5L, dept(5, 1L, "研发中心", "ACTIVE")),
				List.of("a", "c", "x"),
				List.of(member("a", true), member("b", true), member("x", false)),
				Map.of("c", "新人C", "b", "老人B"));

		assertThat(out).extracting(DingTalkOrgImportPendingChange::getChangeType).containsExactly(
				"DEPT_RENAMED", "DEPT_MOVED", "MEMBER_JOINED", "MEMBER_LEFT");
		assertThat(out.get(0).getOldValue()).isEqualTo("AI创新部");
		assertThat(out.get(0).getNewValue()).isEqualTo("AI创新中心");
		assertThat(out.get(0).getSummary()).contains("测试环境-AI创新部");
		assertThat(out.get(1).getNewValue()).isEqualTo("5");
		assertThat(out.get(2).getDingUserid()).isEqualTo("c");
		assertThat(out.get(2).getSummary()).contains("新人C");
		assertThat(out.get(3).getDingUserid()).isEqualTo("b");
		assertThat(out).allMatch(c -> "PENDING".equals(c.getStatus()) && TENANT.equals(c.getTenantId()));
	}

	@Test
	void removedDeptOnlyReportsRemovalOnce() {
		DingTalkOrgImportUnit u = unit(30, "AI创新部", 1L);
		List<DingTalkOrgImportPendingChange> out = DingTalkOrgImportChangeDetector.diff(u,
				Map.of(30L, dept(30, 1L, "AI创新部", "DISABLED")), List.of(), List.of(member("a", true)), Map.of());
		assertThat(out).extracting(DingTalkOrgImportPendingChange::getChangeType).containsExactly("DEPT_REMOVED");

		u.setDingStatus(DingTalkOrgImportChangeDetector.REMOVED);
		assertThat(DingTalkOrgImportChangeDetector.diff(u, Map.of(), List.of(), List.of(member("a", true)), Map.of()))
				.isEmpty();
	}

	@Test
	void detectAllInsertsNewAndObsoletesChangesThatNoLongerApply() {
		DingTalkOrgImportMapper mapper = mock(DingTalkOrgImportMapper.class);
		DingTalkOrgImportUnit u = unit(30, "AI创新部", 1L);
		when(mapper.findUnits(isNull())).thenReturn(List.of(u));
		when(mapper.findMirrorDepts(true)).thenReturn(List.of(dept(30, 1L, "AI创新部", "ACTIVE")));
		DingTalkMirrorMembership m = new DingTalkMirrorMembership();
		m.setDingUserid("c");
		m.setDingDeptId(30L);
		when(mapper.findMirrorMemberships(anyCollection())).thenReturn(List.of(m));
		when(mapper.findMembers(u.getOrgUnitId())).thenReturn(new ArrayList<>(List.of(member("a", true))));
		DingTalkMirrorUser mc = new DingTalkMirrorUser();
		mc.setDingUserid("c");
		mc.setName("新人C");
		when(mapper.findMirrorUsers(anyCollection())).thenReturn(List.of(mc));
		DingTalkOrgImportPendingChange staleRename = new DingTalkOrgImportPendingChange();
		staleRename.setId(UUID.randomUUID());
		staleRename.setChangeType("DEPT_RENAMED");
		staleRename.setSubjectKey("");
		when(mapper.findOpenChangesForUnit(u.getOrgUnitId())).thenReturn(List.of(staleRename));
		when(mapper.insertPendingChangeIfAbsent(any())).thenReturn(1);
		when(mapper.resolvePendingChange(any(), any(), any(), any(), any())).thenReturn(1);

		DingTalkOrgImportChangeDetector.DetectResult result = new DingTalkOrgImportChangeDetector(mapper, mock(PostgresAdvisoryLock.class)).detectAll(null);

		assertThat(result.newChanges()).isEqualTo(2); // c 加入 + a 离开
		assertThat(result.obsoleted()).isEqualTo(1); // 改名已恢复
		verify(mapper).resolvePendingChange(eq(staleRename.getId()), eq("OBSOLETE"), isNull(), any(), any());
	}

	@Test
	void detectAllDoesNothingWithoutImportedUnits() {
		DingTalkOrgImportMapper mapper = mock(DingTalkOrgImportMapper.class);
		when(mapper.findUnits(isNull())).thenReturn(List.of());
		assertThat(new DingTalkOrgImportChangeDetector(mapper, mock(PostgresAdvisoryLock.class)).afterMirrorSynced(UUID.randomUUID(), "SCHEDULED")).isZero();
		verify(mapper, never()).findMirrorDepts(true);
	}

	/** 建议 5：检测先拿导入锁再读基线，避免和「应用 / 忽略」并发时用旧基线把刚处理完的变更再记一次。 */
	@Test
	void detectAllTakesImportLockBeforeReadingBaselines() {
		DingTalkOrgImportMapper mapper = mock(DingTalkOrgImportMapper.class);
		PostgresAdvisoryLock lock = mock(PostgresAdvisoryLock.class);
		when(mapper.findUnits(isNull())).thenReturn(List.of());

		new DingTalkOrgImportChangeDetector(mapper, lock).detectAll(null);

		InOrder order = inOrder(lock, mapper);
		order.verify(lock).lockXact(eq(PostgresAdvisoryLock.LOCK_DINGTALK_ORG_IMPORT), eq(DingTalkOrgImportChangeDetector.LOCK_WAIT_MS));
		order.verify(mapper).findUnits(isNull());
	}

	/** 建议 6：钉钉部门撤销（基线 REMOVED）后又恢复：基线改回 ACTIVE，并继续检测改名等变化。 */
	@Test
	void restoredDeptReactivatesBaselineAndKeepsDetecting() {
		DingTalkOrgImportMapper mapper = mock(DingTalkOrgImportMapper.class);
		DingTalkOrgImportUnit u = unit(30, "AI创新部", 1L);
		u.setDingStatus("REMOVED");
		when(mapper.findUnits(isNull())).thenReturn(List.of(u));
		when(mapper.findMirrorDepts(true)).thenReturn(List.of(dept(30, 1L, "AI创新部（恢复）", "ACTIVE")));
		when(mapper.findMirrorMemberships(anyCollection())).thenReturn(List.of());
		when(mapper.findMembers(u.getOrgUnitId())).thenReturn(new ArrayList<>());
		when(mapper.findOpenChangesForUnit(u.getOrgUnitId())).thenReturn(List.of());
		when(mapper.insertPendingChangeIfAbsent(any())).thenReturn(1);

		DingTalkOrgImportChangeDetector.DetectResult result =
				new DingTalkOrgImportChangeDetector(mapper, mock(PostgresAdvisoryLock.class)).detectAll(null);

		verify(mapper).updateUnitBaseline(u.getOrgUnitId(), "AI创新部", 1L, "ACTIVE");
		assertThat(result.restored()).isEqualTo(1);
		assertThat(result.newChanges()).isEqualTo(1); // 恢复后的改名照常检测到

		// 之后钉钉再次撤销：基线已是 ACTIVE，能再次检测到 DEPT_REMOVED
		List<DingTalkOrgImportPendingChange> again = DingTalkOrgImportChangeDetector.diff(u, Map.of(), List.of(), List.of(),
				Map.of());
		assertThat(again).extracting(DingTalkOrgImportPendingChange::getChangeType).containsExactly("DEPT_REMOVED");
	}
}
