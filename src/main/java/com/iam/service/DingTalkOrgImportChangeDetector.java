package com.iam.service;

import com.iam.config.PostgresAdvisoryLock;
import com.iam.domain.DingTalkMirrorDept;
import com.iam.domain.DingTalkMirrorMembership;
import com.iam.domain.DingTalkMirrorUser;
import com.iam.domain.DingTalkOrgImportMember;
import com.iam.domain.DingTalkOrgImportPendingChange;
import com.iam.domain.DingTalkOrgImportUnit;
import com.iam.mapper.DingTalkOrgImportMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 对比钉钉镜像表与「导入部门」的钉钉基线，把差异记为「待确认变更」。
 * 只读镜像表、只写 dingtalk_org_import_pending_changes：不调钉钉接口，不改 org_units / 成员关系。
 * 镜像同步成功后自动执行（{@link DingTalkOrgSyncListener}），管理台也可手动重新检测。
 * 与导入 / 处理变更共用 {@link PostgresAdvisoryLock#LOCK_DINGTALK_ORG_IMPORT}，避免用旧基线把刚处理完的变更再记一次。
 * 钉钉部门撤销后又恢复：基线自动改回 ACTIVE（之后再撤销还能再次检测到）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DingTalkOrgImportChangeDetector implements DingTalkOrgSyncListener {

	public static final String REMOVED = "REMOVED";
	static final long LOCK_WAIT_MS = 30_000L;

	private final DingTalkOrgImportMapper mapper;
	private final PostgresAdvisoryLock advisoryLock;

	/**
	 * 每周定时同步和手动「刷新快照」都走这里（{@code DingTalkOrgSyncService.notifyListeners}，本身无事务）。
	 * 必须在本方法上声明事务：下面直接调用 {@link #detectAll} 是类内部自调用，不经过 Spring 代理，
	 * {@code detectAll} 自己的 {@code @Transactional} 不会生效。没有这层事务时，导入锁的
	 * {@code pg_advisory_xact_lock} 在自动提交下随语句结束就释放，检测既不与导入/处理变更互斥，也不是原子的。
	 */
	@Override
	@Transactional
	public int afterMirrorSynced(UUID runId, String triggerType) {
		return detectAll(runId).newChanges();
	}

	/**
	 * 管理台「重新检测」经 Spring 代理调用本方法，事务由这里开启。
	 * 同步回调走 {@link #afterMirrorSynced} 的事务（自调用不会再开一层）。
	 */
	@Transactional
	public DetectResult detectAll(UUID runId) {
		// 先拿锁再读基线：等导入 / 处理变更提交后读到的是最新基线
		advisoryLock.lockXact(PostgresAdvisoryLock.LOCK_DINGTALK_ORG_IMPORT, LOCK_WAIT_MS);
		List<DingTalkOrgImportUnit> units = mapper.findUnits(null).stream()
				.filter(u -> Boolean.TRUE.equals(u.getProtectedUnit()))
				.toList();
		if (units.isEmpty()) {
			return new DetectResult(0, 0, 0, 0);
		}
		Map<Long, DingTalkMirrorDept> depts = mapper.findMirrorDepts(true).stream()
				.collect(Collectors.toMap(DingTalkMirrorDept::getDingDeptId, Function.identity(), (a, b) -> a));
		int restored = 0;
		for (DingTalkOrgImportUnit unit : units) {
			DingTalkMirrorDept dept = depts.get(unit.getDingDeptId());
			if (REMOVED.equals(unit.getDingStatus()) && dept != null && "ACTIVE".equals(dept.getStatus())) {
				// 钉钉部门恢复：基线改回 ACTIVE，之后改名 / 再次撤销等都能继续检测到
				mapper.updateUnitBaseline(unit.getOrgUnitId(), unit.getDingName(), unit.getDingParentDeptId(), "ACTIVE");
				unit.setDingStatus("ACTIVE");
				restored++;
				log.info("DingTalk org import: DingTalk dept restored, baseline reactivated: tenantId={} orgUnitId={} "
								+ "orgUnitName={} orgUnitStatus={} dingDeptId={} dingName={} runId={}",
						unit.getTenantId(), unit.getOrgUnitId(), unit.getOrgUnitName(), unit.getOrgUnitStatus(),
						unit.getDingDeptId(), dept.getName(), runId);
			}
		}
		Set<Long> deptIds = units.stream().map(DingTalkOrgImportUnit::getDingDeptId).collect(Collectors.toSet());
		Map<Long, List<String>> membersByDept = new HashMap<>();
		Set<String> userids = new HashSet<>();
		for (DingTalkMirrorMembership m : mapper.findMirrorMemberships(deptIds)) {
			membersByDept.computeIfAbsent(m.getDingDeptId(), k -> new ArrayList<>()).add(m.getDingUserid());
			userids.add(m.getDingUserid());
		}
		List<List<DingTalkOrgImportMember>> baselines = new ArrayList<>();
		for (DingTalkOrgImportUnit unit : units) {
			List<DingTalkOrgImportMember> baseline = mapper.findMembers(unit.getOrgUnitId());
			baselines.add(baseline);
			baseline.forEach(b -> userids.add(b.getDingUserid()));
		}
		Map<String, String> names = userids.isEmpty() ? Map.of()
				: mapper.findMirrorUsers(userids).stream().collect(Collectors.toMap(DingTalkMirrorUser::getDingUserid,
						DingTalkMirrorUser::getName, (a, b) -> a));

		int created = 0;
		int obsolete = 0;
		for (int i = 0; i < units.size(); i++) {
			DingTalkOrgImportUnit unit = units.get(i);
			List<DingTalkOrgImportPendingChange> detected = diff(unit, depts,
					membersByDept.getOrDefault(unit.getDingDeptId(), List.of()), baselines.get(i), names);
			Map<String, DingTalkOrgImportPendingChange> openByKey = new HashMap<>();
			for (DingTalkOrgImportPendingChange open : mapper.findOpenChangesForUnit(unit.getOrgUnitId())) {
				openByKey.put(key(open), open);
			}
			Set<String> detectedKeys = new HashSet<>();
			for (DingTalkOrgImportPendingChange change : detected) {
				change.setDetectedRunId(runId);
				String k = key(change);
				detectedKeys.add(k);
				DingTalkOrgImportPendingChange open = openByKey.get(k);
				if (open != null && !Objects.equals(open.getNewValue(), change.getNewValue())) {
					// 钉钉又变了（如再次改名）：旧记录作废，按最新值重新记一条
					obsolete += mapper.resolvePendingChange(open.getId(), DingTalkOrgImportPendingChange.OBSOLETE, null,
							OffsetDateTime.now(), "钉钉侧再次变化，已由新记录替代");
				}
				created += mapper.insertPendingChangeIfAbsent(change);
			}
			for (DingTalkOrgImportPendingChange open : openByKey.values()) {
				if (!detectedKeys.contains(key(open))) {
					obsolete += mapper.resolvePendingChange(open.getId(), DingTalkOrgImportPendingChange.OBSOLETE, null,
							OffsetDateTime.now(), "钉钉侧已恢复，或该变化已不存在（自动关闭）");
				}
			}
		}
		log.info("DingTalk org import change detection finished: runId={} units={} newPendingChanges={} obsoleted={} "
						+ "restoredDepts={}", runId, units.size(), created, obsolete, restored);
		return new DetectResult(units.size(), created, obsolete, restored);
	}

	/**
	 * 纯函数：单个导入部门与钉钉镜像的差异。部门已从钉钉消失时只报 DEPT_REMOVED（不再逐人报离开，避免刷屏）。
	 */
	static List<DingTalkOrgImportPendingChange> diff(DingTalkOrgImportUnit unit, Map<Long, DingTalkMirrorDept> depts,
			List<String> currentMembers, List<DingTalkOrgImportMember> baseline, Map<String, String> userNames) {
		List<DingTalkOrgImportPendingChange> out = new ArrayList<>();
		DingTalkMirrorDept dept = depts.get(unit.getDingDeptId());
		String iamName = unit.getOrgUnitName();
		if (dept == null || !"ACTIVE".equals(dept.getStatus())) {
			if (!REMOVED.equals(unit.getDingStatus())) {
				out.add(change(unit, DingTalkOrgImportPendingChange.DEPT_REMOVED, "", null,
						"钉钉部门「" + unit.getDingName() + "」(" + unit.getDingDeptId() + ") 已不存在；IAM 部门「" + iamName
								+ "」保持不变，如需停用请确认",
						unit.getDingStatus(), REMOVED));
			}
			return out;
		}
		if (!Objects.equals(unit.getDingName(), dept.getName())) {
			out.add(change(unit, DingTalkOrgImportPendingChange.DEPT_RENAMED, "", null,
					"钉钉部门改名：「" + unit.getDingName() + "」→「" + dept.getName() + "」；IAM 名称「" + iamName + "」未改",
					unit.getDingName(), dept.getName()));
		}
		if (!Objects.equals(unit.getDingParentDeptId(), dept.getParentDingDeptId())) {
			out.add(change(unit, DingTalkOrgImportPendingChange.DEPT_MOVED, "", null,
					"钉钉上级部门变化：" + deptLabel(depts, unit.getDingParentDeptId()) + " → "
							+ deptLabel(depts, dept.getParentDingDeptId()) + "；IAM 层级未改",
					String.valueOf(unit.getDingParentDeptId()), String.valueOf(dept.getParentDingDeptId())));
		}
		Map<String, DingTalkOrgImportMember> base = new LinkedHashMap<>();
		for (DingTalkOrgImportMember m : baseline) {
			base.put(m.getDingUserid(), m);
		}
		Set<String> current = new HashSet<>(currentMembers);
		for (String userid : currentMembers) {
			if (!base.containsKey(userid)) {
				out.add(change(unit, DingTalkOrgImportPendingChange.MEMBER_JOINED, userid, userid,
						"钉钉「" + dept.getName() + "」新增成员：" + userNames.getOrDefault(userid, userid),
						null, userid));
			}
		}
		for (DingTalkOrgImportMember m : baseline) {
			if (Boolean.TRUE.equals(m.getIncluded()) && !current.contains(m.getDingUserid())) {
				out.add(change(unit, DingTalkOrgImportPendingChange.MEMBER_LEFT, m.getDingUserid(), m.getDingUserid(),
						userNames.getOrDefault(m.getDingUserid(), m.getDingUserid()) + " 已不在钉钉「" + dept.getName()
								+ "」；IAM 成员关系未改",
						m.getDingUserid(), null));
			}
		}
		return out;
	}

	private static String deptLabel(Map<Long, DingTalkMirrorDept> depts, Long id) {
		if (id == null) {
			return "（无）";
		}
		DingTalkMirrorDept d = depts.get(id);
		return d == null ? String.valueOf(id) : "「" + d.getName() + "」(" + id + ")";
	}

	private static DingTalkOrgImportPendingChange change(DingTalkOrgImportUnit unit, String type, String subjectKey,
			String dingUserid, String summary, String oldValue, String newValue) {
		DingTalkOrgImportPendingChange c = new DingTalkOrgImportPendingChange();
		c.setId(UUID.randomUUID());
		c.setTenantId(unit.getTenantId());
		c.setOrgUnitId(unit.getOrgUnitId());
		c.setDingDeptId(unit.getDingDeptId());
		c.setChangeType(type);
		c.setSubjectKey(subjectKey == null ? "" : subjectKey);
		c.setDingUserid(dingUserid);
		c.setSummary(summary);
		c.setOldValue(oldValue);
		c.setNewValue(newValue);
		c.setStatus(DingTalkOrgImportPendingChange.PENDING);
		return c;
	}

	private static String key(DingTalkOrgImportPendingChange c) {
		return c.getChangeType() + "|" + (c.getSubjectKey() == null ? "" : c.getSubjectKey());
	}

	/** restored：钉钉里撤销后又恢复、基线已改回 ACTIVE 的导入部门数。 */
	public record DetectResult(int unitsChecked, int newChanges, int obsoleted, int restored) {
	}
}
