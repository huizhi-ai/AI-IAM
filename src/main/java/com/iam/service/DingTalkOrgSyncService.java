package com.iam.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import com.iam.dto.DingTalkDepartmentQuery;
import com.iam.dto.DingTalkDepartmentUpdate;
import com.iam.dto.DingTalkOrgSyncRunResponse;
import com.iam.dto.DingTalkUserQuery;
import com.iam.dto.DingTalkUserUpdate;
import com.iam.mapper.DingTalkDepartmentMapper;
import com.iam.mapper.DingTalkOrgSyncRunMapper;
import com.iam.mapper.DingTalkUserDepartmentMapper;
import com.iam.mapper.DingTalkUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.iam.security.AuthContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 钉钉组织架构同步：先维护 dingtalk_* 镜像表（含部门主管），镜像成功后按开关映射到正式表 org_units /
 * user_org_memberships（见 {@link DingTalkOrgFormalMappingService}）。不新建 IAM 用户、不授予角色。
 * 默认每周一北京时间 6:17（避开整点/半点限流高峰）；创建/更新部门与员工；缺失仅标记 DISABLED + remark。
 * <p>
 * 调用：根部门 department/get 1 次 + 每个部门 department/listsub 1 次 + 每个部门 user/list（每页 100 人）。
 * 部门主管（dingtalk_user_departments.is_leader）只来自 user/list 的 leader（= 是否为本次查询部门的主管），
 * 并据此反推 dingtalk_departments.manager_userids；不再逐部门调用 department/get。
 * 单次调用被钉钉限流时由 {@link DingTalkClient} 退避重试，详见 docs/钉钉组织同步接口说明.md。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DingTalkOrgSyncService {

	public static final String TRIGGER_SCHEDULED = "SCHEDULED";
	public static final String TRIGGER_MANUAL = "MANUAL";

	private final DingTalkProperties properties;
	private final DingTalkClient dingTalkClient;
	private final DingTalkDepartmentMapper departmentMapper;
	private final DingTalkUserMapper userMapper;
	private final DingTalkUserDepartmentMapper userDepartmentMapper;
	private final DingTalkOrgSyncRunMapper syncRunMapper;
	private final DingTalkOrgFormalMappingService formalMappingService;

	private static final ObjectMapper JSON = new ObjectMapper();

	private final AtomicBoolean localRunning = new AtomicBoolean(false);
	/** 镜像同步成功后的扩展回调（如导入部门的「待确认变更」检测）；可选，失败不影响同步结果。 */
	private List<DingTalkOrgSyncListener> listeners = List.of();

	@Autowired(required = false)
	public void setListeners(List<DingTalkOrgSyncListener> listeners) {
		this.listeners = listeners == null ? List.of() : List.copyOf(listeners);
	}

	/** 本进程是否正有同步在执行（管理台展示用；跨副本以 dingtalk_org_sync_runs 的 RUNNING 记录为准）。 */
	public boolean isRunningLocally() {
		return localRunning.get();
	}
	private final AtomicLong lastApiCallAtMs = new AtomicLong(0L);

	@Scheduled(cron = "${iam.dingtalk.org-sync-cron:0 17 6 * * MON}", zone = "${iam.dingtalk.org-sync-zone:Asia/Shanghai}")
	public void scheduledSync() {
		if (!properties.isOrgSyncConfigured()) {
			log.debug("DingTalk org sync skipped: not enabled or not configured");
			return;
		}
		try {
			sync(TRIGGER_SCHEDULED);
		}
		catch (RuntimeException ex) {
			log.error("DingTalk scheduled org sync failed: {} step=scheduled-sync reason={}", orgContext(), ex.getMessage(), ex);
		}
	}

	public DingTalkOrgSyncRunResponse syncManual() {
		if (!properties.isOrgSyncConfigured()) {
			throw BusinessException.badRequest("钉钉组织同步未启用或未配置 clientId/clientSecret");
		}
		log.info("手动触发钉钉组织架构同步....");
		return toResponse(sync(TRIGGER_MANUAL, AuthContext.getUserId(), null));
	}

	/** 管理台手动触发（可能在后台线程执行，触发人需显式传入）。 */
	public DingTalkOrgSyncRunResponse syncManual(UUID triggeredBy, String triggeredByName) {
		if (!properties.isOrgSyncConfigured()) {
			throw BusinessException.badRequest("钉钉组织同步未启用或未配置 clientId/clientSecret");
		}
		log.info("手动触发钉钉组织架构同步: triggeredBy={} ({})", triggeredBy, triggeredByName);
		return toResponse(sync(TRIGGER_MANUAL, triggeredBy, triggeredByName));
	}

	public static DingTalkOrgSyncRunResponse toRunResponse(DingTalkOrgSyncRun run) {
		return run == null ? null : toResponse(run);
	}

	public DingTalkOrgSyncRunResponse latestRun() {
		DingTalkOrgSyncRun run = syncRunMapper.findLatest();
		return run == null ? null : toResponse(run);
	}

	DingTalkOrgSyncRun sync(String triggerType) {
		return sync(triggerType, null, null);
	}

	DingTalkOrgSyncRun sync(String triggerType, UUID triggeredBy, String triggeredByName) {
		if (!localRunning.compareAndSet(false, true)) {
			return skipRun(triggerType, "本进程已有同步在执行", triggeredBy, triggeredByName);
		}
		try {
			DingTalkOrgSyncRun running = syncRunMapper.findLatestRunning();
			if (running != null && !isStale(running)) {
				return skipRun(triggerType, "已有同步任务进行中: " + running.getId(), triggeredBy, triggeredByName);
			}
			if (running != null) {
				running.setStatus("FAILED");
				running.setFinishedAt(OffsetDateTime.now());
				running.setErrorMessage("stale RUNNING marked failed before new sync");
				syncRunMapper.update(running);
			}

			DingTalkOrgSyncRun run = new DingTalkOrgSyncRun();
			run.setId(UUID.randomUUID());
			run.setTriggerType(triggerType);
			run.setStatus("RUNNING");
			run.setStartedAt(OffsetDateTime.now());
			run.setDeptUpserted(0);
			run.setUserUpserted(0);
			run.setDeptDisabled(0);
			run.setUserDisabled(0);
			run.setApiCalls(0);
			run.setTriggeredBy(triggeredBy);
			run.setTriggeredByName(triggeredByName);
			try {
				syncRunMapper.insert(run);
			}
			catch (DuplicateKeyException ex) {
				return skipRun(triggerType, "另一副本已抢先启动同步任务", triggeredBy, triggeredByName);
			}

			AtomicInteger apiCalls = new AtomicInteger(0);
			try {
				MirrorResult mirror = doSync(apiCalls);
				SyncStats stats = mirror.stats();
				List<String> notes = new ArrayList<>(mirror.notes());
				MappingOutcome mapping = runFormalMapping(triggerType, mirror.snapshot());
				if (mapping.note() != null) {
					notes.add(mapping.note());
				}
				applyMappingStats(run, mapping.stats());
				Integer pending = notifyListeners(run, triggerType, notes);
				run.setPendingChanges(pending);
				run.setStatus("SUCCESS");
				run.setErrorMessage(notes.isEmpty() ? null : trimError(String.join("; ", notes)));
				run.setFinishedAt(OffsetDateTime.now());
				run.setDeptUpserted(stats.deptUpserted);
				run.setUserUpserted(stats.userUpserted);
				run.setDeptDisabled(stats.deptDisabled);
				run.setUserDisabled(stats.userDisabled);
				run.setApiCalls(apiCalls.get());
				syncRunMapper.update(run);
				log.info("DingTalk org sync finished. trigger={} depts={} users={} disabledDept={} disabledUser={} apiCalls={}",
						triggerType, stats.deptUpserted, stats.userUpserted,
						stats.deptDisabled, stats.userDisabled, apiCalls.get());
				return run;
			}
			catch (RuntimeException ex) {
				log.error("DingTalk org sync failed: {} trigger={} step=mirror-sync apiCalls={} reason={}",
						orgContext(), triggerType, apiCalls.get(), ex.getMessage(), ex);
				run.setStatus("FAILED");
				run.setFinishedAt(OffsetDateTime.now());
				run.setApiCalls(apiCalls.get());
				run.setErrorMessage(trimError(ex.getMessage()));
				syncRunMapper.update(run);
				throw ex;
			}
		}
		finally {
			localRunning.set(false);
		}
	}

	/**
	 * 镜像成功后映射正式表；开关关闭返回 null。映射失败（事务已回滚）不影响镜像结果，返回失败说明记入同步记录。
	 */
	private MappingOutcome runFormalMapping(String triggerType, DingTalkOrgSnapshot snapshot) {
		if (!properties.isOrgSyncFormalMappingEnabled()) {
			log.debug("DingTalk formal org mapping skipped: iam.dingtalk.org-sync-formal-mapping-enabled=false");
			return new MappingOutcome(null, null);
		}
		String tenantCode = properties.getOrgSyncFormalTenantCode();
		try {
			DingTalkOrgFormalMappingService.MappingStats stats = formalMappingService.map(snapshot, tenantCode);
			return new MappingOutcome(linkSuggestionNote(stats), stats);
		}
		catch (RuntimeException ex) {
			log.error("DingTalk formal org mapping failed (mirror tables are already synced, formal tables rolled back): "
							+ "{} trigger={} step=formal-mapping reason={}",
					orgContext(), triggerType, ex.getMessage(), ex);
			return new MappingOutcome("正式表映射失败(租户=" + tenantCode + "): " + ex.getMessage(), null);
		}
	}

	private static void applyMappingStats(DingTalkOrgSyncRun run, DingTalkOrgFormalMappingService.MappingStats stats) {
		if (stats == null) {
			return;
		}
		run.setUnitsCreated(stats.unitsCreated());
		run.setUnitsUpdated(stats.unitsUpdated());
		run.setUnitsDisabled(stats.unitsDisabled());
		run.setUsersMatched(stats.usersMatched());
		run.setMembershipsAdded(stats.membershipsAdded());
		run.setMembershipsRemoved(stats.membershipsRemoved());
	}

	/** 镜像成功后通知扩展（导入部门变更检测等）；单个扩展失败只记一条说明，不影响本次同步结果。 */
	private Integer notifyListeners(DingTalkOrgSyncRun run, String triggerType, List<String> notes) {
		if (listeners.isEmpty()) {
			return null;
		}
		int total = 0;
		for (DingTalkOrgSyncListener listener : listeners) {
			try {
				total += listener.afterMirrorSynced(run.getId(), triggerType);
			}
			catch (RuntimeException ex) {
				log.error("DingTalk org sync listener failed (mirror already synced): {} trigger={} runId={} "
								+ "step=after-mirror-listener listener={} reason={}",
						orgContext(), triggerType, run.getId(), listener.getClass().getSimpleName(), ex.getMessage(), ex);
				notes.add("同步后处理失败(" + listener.getClass().getSimpleName() + "): " + ex.getMessage());
			}
		}
		if (total > 0) {
			notes.add("导入部门发现 " + total + " 条钉钉变更，待管理员确认");
		}
		return total;
	}

	/** 同名手工部门的建议关联写进同步记录摘要，方便管理台看到；没有则 null。 */
	static String linkSuggestionNote(DingTalkOrgFormalMappingService.MappingStats stats) {
		if (stats == null || stats.linkSuggestions() == null || stats.linkSuggestions().isEmpty()) {
			return null;
		}
		return "建议关联(同名手工部门，未自动关联，请人工确认) " + stats.linkSuggestions().size() + " 个: "
				+ String.join(", ", stats.linkSuggestions());
	}

	private MirrorResult doSync(AtomicInteger apiCalls) {
		Runnable throttle = this::throttle;
		OffsetDateTime syncedAt = OffsetDateTime.now();
		String disableRemark = "sync: not found in DingTalk at " + syncedAt;

		// 1) 拉全量部门（BFS），根部门单独 get
		Map<Long, DingTalkDeptInfo> remoteDepts = new LinkedHashMap<>();
		DingTalkDeptInfo root = dingTalkClient.getDepartment(DingTalkClient.ROOT_DEPT_ID, apiCalls, throttle);
		remoteDepts.put(root.getDeptId(), root);

		ArrayDeque<Long> queue = new ArrayDeque<>();
		queue.add(DingTalkClient.ROOT_DEPT_ID);
		while (!queue.isEmpty()) {
			long parentId = queue.removeFirst();
			List<DingTalkDeptInfo> children = dingTalkClient.listSubDepartments(parentId, apiCalls, throttle);
			for (DingTalkDeptInfo child : children) {
				if (remoteDepts.putIfAbsent(child.getDeptId(), child) == null) {
					queue.add(child.getDeptId());
				}
			}
		}

		// 2) 按部门分页拉用户并去重（同一 userid 多部门只保留一份详情，合并部门关系）。
		//    部门主管只看 user/list 的 leader（= 是否为本次查询部门的主管），不再逐部门调 department/get。
		List<String> notes = new ArrayList<>();
		Map<String, DingTalkOrgUserInfo> remoteUsers = new LinkedHashMap<>();
		Map<String, Set<Long>> userDeptIds = new HashMap<>();
		Map<String, Set<Long>> userLeaderDeptIds = new HashMap<>();
		int pageSize = Math.min(Math.max(properties.getOrgSyncUserPageSize(), 1), 100);

		for (Long deptId : remoteDepts.keySet()) {
			long cursor = 0L;
			boolean hasMore = true;
			while (hasMore) {
				DingTalkUserListPage page = dingTalkClient.listUsersByDept(deptId, cursor, pageSize, apiCalls, throttle);
				for (DingTalkOrgUserInfo user : page.getUsers()) {
					if (!StringUtils.hasText(user.getUserid())) {
						continue;
					}
					remoteUsers.putIfAbsent(user.getUserid(), user);
					Set<Long> depts = userDeptIds.computeIfAbsent(user.getUserid(), k -> new LinkedHashSet<>());
					if (user.getDeptIdList() != null && !user.getDeptIdList().isEmpty()) {
						depts.addAll(user.getDeptIdList());
					}
					else {
						depts.add(deptId);
					}
					Set<Long> leaderOf = userLeaderDeptIds.computeIfAbsent(user.getUserid(), k -> new HashSet<>());
					// leader_in_dept 只有 user/get 返回；user/list 里通常没有，有就一并算上
					if (user.getLeaderDeptIdList() != null) {
						leaderOf.addAll(user.getLeaderDeptIdList());
					}
					if (Boolean.TRUE.equals(user.getLeader())) {
						leaderOf.add(deptId);
					}
				}
				hasMore = page.isHasMore();
				cursor = page.getNextCursor();
			}
		}

		// 2.5) 由员工侧的主管标记反推每个部门的主管列表（写回 dingtalk_departments.manager_userids，按 user/list 出现顺序）
		Map<Long, List<String>> deptLeaders = deriveDeptLeaders(remoteDepts.keySet(), remoteUsers.keySet(), userLeaderDeptIds);
		for (DingTalkDeptInfo info : remoteDepts.values()) {
			info.setManagerUserids(deptLeaders.get(info.getDeptId()));
		}

		// 3) Upsert 部门
		int deptUpserted = 0;
		for (DingTalkDeptInfo info : remoteDepts.values()) {
			upsertDepartment(info, syncedAt);
			deptUpserted++;
		}
		List<Long> activeDeptIds = new ArrayList<>(remoteDepts.keySet());
		int deptDisabled = departmentMapper.disableMissing(activeDeptIds, disableRemark);

		// 4) Upsert 用户 + 部门关系
		int userUpserted = 0;
		for (DingTalkOrgUserInfo info : remoteUsers.values()) {
			upsertUser(info, syncedAt);
			syncMemberships(info.getUserid(),
					userDeptIds.getOrDefault(info.getUserid(), Set.of()),
					userLeaderDeptIds.getOrDefault(info.getUserid(), Set.of()));
			userUpserted++;
		}
		List<String> activeUserids = new ArrayList<>(remoteUsers.keySet());
		int userDisabled = 0;
		if (!activeUserids.isEmpty()) {
			userDisabled = userMapper.disableMissing(activeUserids, disableRemark);
		}
		else {
			// 全公司 0 人极少见；更常见是通讯录权限不足返回空列表。避免误把本地全员 DISABLED。
			log.warn("DingTalk org sync got 0 users across {} depts; skip user disable. {} step=disable-missing-users "
					+ "reason=empty user list (likely missing contact permission)", remoteDepts.size(), orgContext());
		}

		DingTalkOrgSnapshot snapshot = new DingTalkOrgSnapshot(remoteDepts, remoteUsers, userDeptIds, deptLeaders);
		return new MirrorResult(new SyncStats(deptUpserted, userUpserted, deptDisabled, userDisabled), snapshot, notes);
	}

	/**
	 * 部门 → 主管 userid 列表。userLeaderDeptIds 的遍历顺序即员工在 user/list 中首次出现的顺序，保证结果稳定；
	 * 没有主管的部门给空列表（不是 null），表示“钉钉里这个部门没有主管”。
	 */
	static Map<Long, List<String>> deriveDeptLeaders(Set<Long> deptIds, Set<String> userOrder,
			Map<String, Set<Long>> userLeaderDeptIds) {
		Map<Long, List<String>> result = new LinkedHashMap<>();
		for (Long deptId : deptIds) {
			result.put(deptId, new ArrayList<>());
		}
		for (String userid : userOrder) {
			for (Long leaderDeptId : userLeaderDeptIds.getOrDefault(userid, Set.of())) {
				List<String> leaders = result.get(leaderDeptId);
				if (leaders != null && !leaders.contains(userid)) {
					leaders.add(userid);
				}
			}
		}
		result.replaceAll((k, v) -> List.copyOf(v));
		return result;
	}

	private void upsertDepartment(DingTalkDeptInfo info, OffsetDateTime syncedAt) {
		DingTalkDepartmentQuery q = new DingTalkDepartmentQuery();
		q.setDingDeptIds(info.getDeptId());
		List<DingTalkDepartment> existing = departmentMapper.selectByQuery(q);
		if (existing.isEmpty()) {
			DingTalkDepartment row = new DingTalkDepartment();
			row.setId(UUID.randomUUID());
			row.setDingDeptId(info.getDeptId());
			row.setParentDingDeptId(info.getParentId());
			row.setName(StringUtils.hasText(info.getName()) ? info.getName() : ("dept-" + info.getDeptId()));
			row.setDeptOrder(info.getOrder() == null ? 0 : info.getOrder());
			row.setManagerUserids(toJson(info.getManagerUserids()));
			row.setStatus("ACTIVE");
			row.setRemark(null);
			row.setSyncedAt(syncedAt);
			row.setCreatedAt(syncedAt);
			row.setUpdatedAt(syncedAt);
			departmentMapper.insert(row);
			return;
		}
		DingTalkDepartmentUpdate update = new DingTalkDepartmentUpdate();
		update.setDingDeptId(info.getDeptId());
		if (info.getParentId() != null) {
			update.setParentDingDeptId(info.getParentId());
		}
		else {
			update.setHasClearParentDingDeptId(true);
			update.setClearParentDingDeptId(null);
		}
		update.setName(StringUtils.hasText(info.getName()) ? info.getName() : ("dept-" + info.getDeptId()));
		update.setDeptOrder(info.getOrder() == null ? 0 : info.getOrder());
		update.setManagerUserids(toJson(info.getManagerUserids()));
		update.setStatus("ACTIVE");
		update.setHasClearRemark(true);
		update.setClearRemark(null);
		update.setSyncedAt(syncedAt);
		departmentMapper.updateByQuery(update);
	}

	private void upsertUser(DingTalkOrgUserInfo info, OffsetDateTime syncedAt) {
		DingTalkUserQuery q = new DingTalkUserQuery();
		q.setDingUserids(info.getUserid());
		List<DingTalkUser> existing = userMapper.selectByQuery(q);
		if (existing.isEmpty()) {
			DingTalkUser row = new DingTalkUser();
			row.setId(UUID.randomUUID());
			row.setDingUserid(info.getUserid());
			row.setUnionId(info.getUnionId());
			row.setOpenId(info.getOpenId());
			row.setName(StringUtils.hasText(info.getName()) ? info.getName() : info.getUserid());
			row.setMobile(info.getMobile());
			row.setEmail(info.getEmail());
			row.setOrgEmail(info.getOrgEmail());
			row.setJobNumber(info.getJobNumber());
			row.setTitle(info.getTitle());
			row.setAvatar(info.getAvatar());
			row.setHiredDate(info.getHiredDate());
			row.setDingActive(info.getActive());
			row.setAdmin(info.getAdmin());
			row.setBoss(info.getBoss());
			// user/list 不返回 manager_userid（只有 user/get 有），通常为 null；不为它额外调用 user/get
			row.setManagerUserid(info.getManagerUserid());
			row.setStatus("ACTIVE");
			row.setSyncedAt(syncedAt);
			row.setCreatedAt(syncedAt);
			row.setUpdatedAt(syncedAt);
			userMapper.insert(row);
			return;
		}
		DingTalkUserUpdate update = new DingTalkUserUpdate();
		update.setDingUserid(info.getUserid());
		setOrClear(update::setUnionId, update::setHasClearUnionId, update::setClearUnionId, info.getUnionId());
		setOrClear(update::setOpenId, update::setHasClearOpenId, update::setClearOpenId, info.getOpenId());
		update.setName(StringUtils.hasText(info.getName()) ? info.getName() : info.getUserid());
		setOrClear(update::setMobile, update::setHasClearMobile, update::setClearMobile, info.getMobile());
		setOrClear(update::setEmail, update::setHasClearEmail, update::setClearEmail, info.getEmail());
		setOrClear(update::setOrgEmail, update::setHasClearOrgEmail, update::setClearOrgEmail, info.getOrgEmail());
		setOrClear(update::setJobNumber, update::setHasClearJobNumber, update::setClearJobNumber, info.getJobNumber());
		setOrClear(update::setTitle, update::setHasClearTitle, update::setClearTitle, info.getTitle());
		setOrClear(update::setAvatar, update::setHasClearAvatar, update::setClearAvatar, info.getAvatar());
		setOrClear(update::setHiredDate, update::setHasClearHiredDate, update::setClearHiredDate, info.getHiredDate());
		if (info.getActive() != null) {
			update.setDingActive(info.getActive());
		}
		if (info.getAdmin() != null) {
			update.setAdmin(info.getAdmin());
		}
		if (info.getBoss() != null) {
			update.setBoss(info.getBoss());
		}
		// manager_userid 只在钉钉确实返回时更新，缺失不清空（user/list 本来就不返回该字段）
		if (info.getManagerUserid() != null) {
			update.setManagerUserid(info.getManagerUserid());
		}
		update.setStatus("ACTIVE");
		update.setHasClearRemark(true);
		update.setClearRemark(null);
		update.setSyncedAt(syncedAt);
		userMapper.updateByQuery(update);
	}

	/** 主管列表序列化为 JSON 数组文本；null 保持 null（不更新）。 */
	static String toJson(List<String> userids) {
		if (userids == null) {
			return null;
		}
		try {
			return JSON.writeValueAsString(userids);
		}
		catch (JsonProcessingException ex) {
			throw new IllegalStateException("serialize manager userids failed: " + userids, ex);
		}
	}

	/** 失败日志统一带上：钉钉应用 + 正式表目标租户。 */
	private String orgContext() {
		return "dingtalkApp=" + properties.getClientId() + " tenant=" + properties.getOrgSyncFormalTenantCode();
	}

	private void syncMemberships(String dingUserid, Set<Long> deptIds, Set<Long> leaderDeptIds) {
		List<Long> ids = new ArrayList<>(deptIds);
		if (ids.isEmpty()) {
			userDepartmentMapper.deleteByDingUserid(dingUserid);
			return;
		}
		int order = 0;
		for (Long deptId : ids) {
			DingTalkUserDepartment rel = new DingTalkUserDepartment();
			rel.setDingUserid(dingUserid);
			rel.setDingDeptId(deptId);
			rel.setIsLeader(leaderDeptIds.contains(deptId));
			rel.setDeptOrder(order++);
			userDepartmentMapper.upsert(rel);
		}
		userDepartmentMapper.deleteMissingForUser(dingUserid, ids);
	}

	private static void setOrClear(java.util.function.Consumer<String> setValue,
			java.util.function.Consumer<Boolean> setHasClear,
			java.util.function.Consumer<String> setClearValue,
			String value) {
		if (value != null) {
			setValue.accept(value);
		}
		else {
			setHasClear.accept(true);
			setClearValue.accept(null);
		}
	}

	private void throttle() {
		long interval = Math.max(0L, properties.getOrgSyncApiIntervalMs());
		if (interval <= 0) {
			return;
		}
		long now = System.currentTimeMillis();
		long last = lastApiCallAtMs.get();
		long wait = last + interval - now;
		if (wait > 0) {
			try {
				Thread.sleep(wait);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				throw new BusinessException(com.iam.common.ErrorCodes.INTERNAL, "钉钉同步被中断");
			}
		}
		lastApiCallAtMs.set(System.currentTimeMillis());
	}

	private boolean isStale(DingTalkOrgSyncRun running) {
		if (running.getStartedAt() == null) {
			return true;
		}
		OffsetDateTime threshold = OffsetDateTime.now(ZoneOffset.UTC)
				.minusMinutes(Math.max(1, properties.getOrgSyncStaleRunningMinutes()));
		return running.getStartedAt().isBefore(threshold);
	}

	private DingTalkOrgSyncRun skipRun(String triggerType, String reason, UUID triggeredBy, String triggeredByName) {
		DingTalkOrgSyncRun run = new DingTalkOrgSyncRun();
		run.setId(UUID.randomUUID());
		run.setTriggerType(triggerType);
		run.setStatus("SKIPPED");
		run.setStartedAt(OffsetDateTime.now());
		run.setFinishedAt(OffsetDateTime.now());
		run.setDeptUpserted(0);
		run.setUserUpserted(0);
		run.setDeptDisabled(0);
		run.setUserDisabled(0);
		run.setApiCalls(0);
		run.setErrorMessage(reason);
		run.setTriggeredBy(triggeredBy);
		run.setTriggeredByName(triggeredByName);
		syncRunMapper.insert(run);
		log.info("DingTalk org sync skipped: {}", reason);
		return run;
	}

	private static String trimError(String message) {
		if (message == null) {
			return "unknown error";
		}
		return message.length() <= 2000 ? message : message.substring(0, 2000);
	}

	private static DingTalkOrgSyncRunResponse toResponse(DingTalkOrgSyncRun run) {
		DingTalkOrgSyncRunResponse r = new DingTalkOrgSyncRunResponse();
		r.setId(run.getId());
		r.setTriggerType(run.getTriggerType());
		r.setStatus(run.getStatus());
		r.setStartedAt(run.getStartedAt());
		r.setFinishedAt(run.getFinishedAt());
		r.setDeptUpserted(run.getDeptUpserted());
		r.setUserUpserted(run.getUserUpserted());
		r.setDeptDisabled(run.getDeptDisabled());
		r.setUserDisabled(run.getUserDisabled());
		r.setApiCalls(run.getApiCalls());
		r.setErrorMessage(run.getErrorMessage());
		r.setTriggeredBy(run.getTriggeredBy());
		r.setTriggeredByName(run.getTriggeredByName());
		r.setUnitsCreated(run.getUnitsCreated());
		r.setUnitsUpdated(run.getUnitsUpdated());
		r.setUnitsDisabled(run.getUnitsDisabled());
		r.setUsersMatched(run.getUsersMatched());
		r.setMembershipsAdded(run.getMembershipsAdded());
		r.setMembershipsRemoved(run.getMembershipsRemoved());
		r.setPendingChanges(run.getPendingChanges());
		return r;
	}

	private record SyncStats(int deptUpserted, int userUpserted, int deptDisabled, int userDisabled) {
	}

	private record MappingOutcome(String note, DingTalkOrgFormalMappingService.MappingStats stats) {
	}

	private record MirrorResult(SyncStats stats, DingTalkOrgSnapshot snapshot, List<String> notes) {
	}
}
