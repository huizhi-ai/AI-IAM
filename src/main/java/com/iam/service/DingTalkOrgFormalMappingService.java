package com.iam.service;

import com.iam.client.DingTalkClient;
import com.iam.client.dingtalk.DingTalkDeptInfo;
import com.iam.client.dingtalk.DingTalkOrgUserInfo;
import com.iam.common.AmbiguousEmailException;
import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.PostgresAdvisoryLock;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.OrgUnit;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserOrgMembership;
import com.iam.domain.UserTypes;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 把钉钉组织快照映射到正式表 org_units / user_org_memberships（含 org_units.leader_user_id），幂等。
 * <p>
 * 规则：
 * <ul>
 *   <li>钉钉根部门（企业本身，dept_id=1）不建正式部门；其一级子部门作为顶层部门（depth=0），与现有手工部门（如 /ai）同层。</li>
 *   <li>按 org_units.ding_dept_id 对应钉钉部门。同步新建的部门 code = {@code dd-<dept_id>}，称“托管部门”：
 *       名称、上级、path、depth、排序、状态都以钉钉为准；钉钉里消失只置 DISABLED，绝不删除。</li>
 *   <li>手工部门（code 不是 {@code dd-<dept_id>}，如 V6 预置的「AI创新产品部」/ai）：同步<b>不会</b>按名字自动关联
 *       （不写 ding_dept_id、不改层级）。与某个钉钉部门同名时只记一条“建议关联”（INFO 日志 + 同步记录摘要），
 *       该钉钉部门照常建成托管部门。已经有 ding_dept_id 的手工部门（人工绑定或旧版本按名字关联过的）仍按原规则：
 *       不改 code/名称/上级/path/排序/状态，也不会因钉钉里消失而停用；只追加成员关系，负责人仅在为空时补上。</li>
 *   <li>员工只匹配已有 IAM 用户：federated_identities(DINGTALK, subject=unionId) 优先，其次 users.email = 钉钉 email / org_email；
 *       IAM 用户须 ACTIVE 且在该租户 tenant_memberships 为 ACTIVE。绝不新建用户、不加租户成员、不授予任何角色。</li>
 *   <li>成员关系：对匹配上的用户补齐其钉钉部门对应的正式部门；只从托管部门里移除已不在钉钉该部门的关系，手工部门里的关系不动。</li>
 *   <li>负责人：取钉钉主管（user/list leader=true，钉钉可多主管）中第一个匹配上的 IAM 用户；
 *       一个都匹配不上时保留现有 leader_user_id，不清空（避免覆盖管理台手工设置）。</li>
 * </ul>
 * 整体一个事务：中途异常全部回滚，镜像表不受影响。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DingTalkOrgFormalMappingService {

	public static final String MANAGED_CODE_PREFIX = "dd-";

	private final TenantMapper tenantMapper;
	private final OrgUnitMapper orgUnitMapper;
	private final UserMapper userMapper;
	private final FederatedIdentityMapper federatedIdentityMapper;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final UserOrgMembershipMapper userOrgMembershipMapper;
	/** 可选：管理台导入的受保护部门（没有该 Bean 时行为与旧版完全一致）。 */
	private DingTalkOrgUnitProtection protection;

	@Autowired(required = false)
	public void setProtection(DingTalkOrgUnitProtection protection) {
		this.protection = protection;
	}

	/** 等「钉钉导入 / 处理变更」释放锁的最长时间；导入和处理变更都很短。 */
	static final long IMPORT_LOCK_WAIT_MS = 60_000L;

	/** 可选：与管理台钉钉导入 / 处理变更互斥（没有该 Bean 时行为与旧版完全一致）。 */
	private PostgresAdvisoryLock advisoryLock;

	@Autowired(required = false)
	public void setAdvisoryLock(PostgresAdvisoryLock advisoryLock) {
		this.advisoryLock = advisoryLock;
	}

	@Transactional
	public MappingStats map(DingTalkOrgSnapshot snapshot, String tenantCode) {
		Tenant tenant = StringUtils.hasText(tenantCode) ? tenantMapper.findByCode(tenantCode.trim()) : null;
		if (tenant == null || !"ACTIVE".equals(tenant.getStatus())) {
			throw new BusinessException(ErrorCodes.INTERNAL,
					"钉钉组织正式表映射失败: 租户 " + tenantCode + " 不存在或未启用（步骤=查找目标租户）");
		}
		if (advisoryLock != null && protection != null) {
			// 与管理台导入 / 处理变更 / 变更检测共用一把锁：导入正在写 org_units 时等它结束（最多 60s），避免并发冲突
			try {
				advisoryLock.lockXact(PostgresAdvisoryLock.LOCK_DINGTALK_ORG_IMPORT, IMPORT_LOCK_WAIT_MS);
			}
			catch (RuntimeException ex) {
				throw new BusinessException(ErrorCodes.INTERNAL, "钉钉组织正式表映射失败: 租户 " + tenantCode
						+ " 等待管理台钉钉导入 / 变更处理结束超时（" + IMPORT_LOCK_WAIT_MS / 1000 + "s），本次未写正式表（步骤=获取导入锁）: "
						+ ex.getMessage());
			}
		}
		Ctx ctx = new Ctx(tenant);
		if (protection != null) {
			ctx.protectedUnitIds.addAll(protection.protectedOrgUnitIds(tenant.getId()));
		}
		for (OrgUnit unit : orgUnitMapper.findByTenantId(tenant.getId())) {
			ctx.unitsById.put(unit.getId(), unit);
			ctx.usedCodes.add(unit.getCode());
			if (unit.getDingDeptId() != null) {
				ctx.unitsByDingDeptId.put(unit.getDingDeptId(), unit);
			}
			else {
				ctx.unboundByName.computeIfAbsent(unit.getName(), k -> new ArrayList<>()).add(unit);
			}
		}
		Map<String, Integer> dingNameCounts = new HashMap<>();
		for (DingTalkDeptInfo dept : snapshot.depts().values()) {
			if (dept.getDeptId() != DingTalkClient.ROOT_DEPT_ID) {
				dingNameCounts.merge(dept.getName(), 1, Integer::sum);
			}
		}

		// 1) 部门：BFS 顺序，父部门先处理
		for (DingTalkDeptInfo dept : snapshot.depts().values()) {
			if (dept.getDeptId() == DingTalkClient.ROOT_DEPT_ID) {
				continue;
			}
			mapDepartment(ctx, dept, dingNameCounts);
		}
		disableMissingDepartments(ctx, snapshot);

		// 2) 员工 → IAM 用户 → 成员关系
		Map<String, UUID> dingToIam = new HashMap<>();
		for (DingTalkOrgUserInfo info : snapshot.users().values()) {
			UUID userId = resolveIamUser(ctx, info);
			if (userId == null) {
				ctx.usersUnmatched++;
				continue;
			}
			ctx.usersMatched++;
			dingToIam.put(info.getUserid(), userId);
			syncUserMemberships(ctx, info, userId, snapshot.userDeptIds().getOrDefault(info.getUserid(), Set.of()));
		}

		// 3) 负责人
		for (Map.Entry<Long, OrgUnit> e : ctx.resolved.entrySet()) {
			syncLeader(ctx, e.getKey(), e.getValue(),
					snapshot.deptLeaderUserids().getOrDefault(e.getKey(), List.of()), dingToIam);
		}

		MappingStats stats = new MappingStats(ctx.unitsCreated, ctx.unitsUpdated, ctx.unitsDisabled,
				ctx.unitsSkipped, ctx.usersMatched, ctx.usersUnmatched, ctx.membershipsAdded, ctx.membershipsRemoved,
				ctx.leadersSet, List.copyOf(ctx.linkSuggestions));
		log.info("DingTalk formal org mapping finished. tenant={}({}) {}", tenant.getCode(), tenant.getId(), stats);
		return stats;
	}

	private void mapDepartment(Ctx ctx, DingTalkDeptInfo dept, Map<String, Integer> dingNameCounts) {
		long deptId = dept.getDeptId();
		// 不再按名字自动关联手工部门：同名只记“建议关联”（每次同步都会提示，直到人工绑定）；
		// 钉钉部门照常按托管部门（dd-<dept_id>）新建/更新，手工部门不动
		suggestLinkBySameName(ctx, dept, dingNameCounts);
		OrgUnit parent = null;
		Long parentDeptId = dept.getParentId();
		if (parentDeptId != null && parentDeptId != DingTalkClient.ROOT_DEPT_ID) {
			parent = ctx.resolved.get(parentDeptId);
			if (parent == null) {
				ctx.unitsSkipped++;
				log.warn("DingTalk formal mapping skipped dept: tenant={}({}) step=resolve-parent deptId={} name={} parentDeptId={} "
								+ "reason=parent dept was not mapped (skipped earlier or missing)",
						ctx.tenant.getCode(), ctx.tenant.getId(), deptId, dept.getName(), parentDeptId);
				return;
			}
		}

		OrgUnit unit = ctx.unitsByDingDeptId.get(deptId);
		if (unit != null) {
			if (ctx.isProtected(unit)) {
				// 管理台导入的部门：名称/层级/状态由管理员维护，同步不改；仍可作为钉钉子部门的上级
				log.debug("DingTalk formal mapping kept protected (imported) org unit unchanged: tenant={} orgUnitId={} deptId={}",
						ctx.tenant.getCode(), unit.getId(), deptId);
			}
			else if (isManaged(unit)) {
				updateManaged(ctx, unit, dept, parent);
			}
			ctx.resolved.put(deptId, unit);
			return;
		}

		String code = MANAGED_CODE_PREFIX + deptId;
		if (ctx.usedCodes.contains(code)) {
			ctx.unitsSkipped++;
			log.warn("DingTalk formal mapping skipped dept: tenant={}({}) step=create-org-unit deptId={} name={} "
							+ "reason=org unit code {} already used by an unlinked org unit",
					ctx.tenant.getCode(), ctx.tenant.getId(), deptId, dept.getName(), code);
			return;
		}
		OrgUnit elsewhere = orgUnitMapper.findByDingDeptId(deptId);
		if (elsewhere != null) {
			ctx.unitsSkipped++;
			log.warn("DingTalk formal mapping skipped dept: tenant={}({}) step=create-org-unit deptId={} name={} "
							+ "reason=deptId already linked to org unit {} in tenant {}",
					ctx.tenant.getCode(), ctx.tenant.getId(), deptId, dept.getName(),
					elsewhere.getId(), elsewhere.getTenantId());
			return;
		}
		OrgUnit created = new OrgUnit();
		created.setId(UUID.randomUUID());
		created.setTenantId(ctx.tenant.getId());
		created.setCode(code);
		created.setDingDeptId(deptId);
		created.setStatus("ACTIVE");
		applyDept(created, dept, parent);
		orgUnitMapper.insert(created);
		ctx.usedCodes.add(code);
		ctx.unitsById.put(created.getId(), created);
		ctx.unitsByDingDeptId.put(deptId, created);
		ctx.resolved.put(deptId, created);
		ctx.unitsCreated++;
	}

	/**
	 * 本租户有未关联钉钉的同名手工部门时，记录“建议关联”（日志 + 同步记录摘要），由管理员确认后手工绑定。
	 * 只读：不写 ding_dept_id，不改手工部门的 code/名称/上级/path。
	 */
	private void suggestLinkBySameName(Ctx ctx, DingTalkDeptInfo dept, Map<String, Integer> dingNameCounts) {
		List<OrgUnit> sameName = ctx.unboundByName.getOrDefault(dept.getName(), List.of());
		if (sameName.isEmpty()) {
			return;
		}
		int dingSameName = dingNameCounts.getOrDefault(dept.getName(), 0);
		for (OrgUnit manual : sameName) {
			String suggestion = manual.getPath() + "(" + manual.getId() + ") ~ 钉钉 " + dept.getDeptId()
					+ " " + dept.getName();
			ctx.linkSuggestions.add(suggestion);
			log.info("DingTalk formal mapping suggested link (not applied): tenant={}({}) orgUnitId={} code={} path={} "
							+ "name={} <-> deptId={} parentDeptId={} dingtalkSameNameCount={} manualSameNameCount={} "
							+ "reason=same name; manual org units are never auto-linked, bind it in the admin console "
							+ "if they are the same department",
					ctx.tenant.getCode(), ctx.tenant.getId(), manual.getId(), manual.getCode(), manual.getPath(),
					manual.getName(), dept.getDeptId(), dept.getParentId(), dingSameName, sameName.size());
		}
	}

	private void updateManaged(Ctx ctx, OrgUnit unit, DingTalkDeptInfo dept, OrgUnit parent) {
		OrgUnit before = copy(unit);
		applyDept(unit, dept, parent);
		unit.setStatus("ACTIVE");
		if (!Objects.equals(before.getName(), unit.getName())
				|| !Objects.equals(before.getParentId(), unit.getParentId())
				|| !Objects.equals(before.getPath(), unit.getPath())
				|| !Objects.equals(before.getDepth(), unit.getDepth())
				|| !Objects.equals(before.getSortOrder(), unit.getSortOrder())
				|| !Objects.equals(before.getStatus(), unit.getStatus())) {
			orgUnitMapper.update(unit);
			ctx.unitsUpdated++;
			if (!Objects.equals(before.getPath(), unit.getPath()) && before.getPath() != null) {
				rebaseDescendants(ctx, before.getPath(), unit.getPath(),
						(unit.getDepth() == null ? 0 : unit.getDepth()) - (before.getDepth() == null ? 0 : before.getDepth()));
			}
		}
	}

	/**
	 * 部门 path 变了（换上级）时，与管理台一致级联平移所有下级（含挂在托管部门下的手工部门）的 path/depth；
	 * 同步更新内存里的副本，保证后续比较与幂等计数准确。
	 */
	private void rebaseDescendants(Ctx ctx, String oldPath, String newPath, int depthDelta) {
		int rebased = orgUnitMapper.rebaseDescendants(ctx.tenant.getId(), oldPath, newPath, depthDelta);
		String prefix = oldPath + "/";
		for (OrgUnit u : ctx.unitsById.values()) {
			if (u.getPath() != null && u.getPath().startsWith(prefix)) {
				u.setPath(newPath + u.getPath().substring(oldPath.length()));
				u.setDepth((u.getDepth() == null ? 0 : u.getDepth()) + depthDelta);
			}
		}
		if (rebased > 0) {
			log.info("DingTalk formal mapping rebased descendants: tenant={}({}) {} -> {} depthDelta={} rows={}",
					ctx.tenant.getCode(), ctx.tenant.getId(), oldPath, newPath, depthDelta, rebased);
		}
	}

	private static void applyDept(OrgUnit unit, DingTalkDeptInfo dept, OrgUnit parent) {
		unit.setName(StringUtils.hasText(dept.getName()) ? dept.getName() : ("dept-" + dept.getDeptId()));
		unit.setSortOrder(dept.getOrder() == null ? 0 : dept.getOrder());
		if (parent == null) {
			unit.setParentId(null);
			unit.setDepth(0);
			unit.setPath("/" + unit.getCode());
		}
		else {
			unit.setParentId(parent.getId());
			unit.setDepth((parent.getDepth() == null ? 0 : parent.getDepth()) + 1);
			unit.setPath(parent.getPath() + "/" + unit.getCode());
		}
	}

	private void disableMissingDepartments(Ctx ctx, DingTalkOrgSnapshot snapshot) {
		boolean onlyRoot = snapshot.depts().keySet().stream().allMatch(id -> id == DingTalkClient.ROOT_DEPT_ID);
		if (onlyRoot) {
			// 钉钉只返回根部门多半是通讯录权限不足，避免把全部托管部门误停用
			log.warn("DingTalk formal mapping skipped disabling: tenant={}({}) step=disable-missing-depts "
					+ "reason=snapshot has no sub-departments (likely missing contact permission)",
					ctx.tenant.getCode(), ctx.tenant.getId());
			return;
		}
		for (OrgUnit unit : new ArrayList<>(ctx.unitsById.values())) {
			if (unit.getDingDeptId() == null || !isManaged(unit) || ctx.isProtected(unit) || !"ACTIVE".equals(unit.getStatus())
					|| snapshot.depts().containsKey(unit.getDingDeptId())) {
				continue;
			}
			orgUnitMapper.updateStatus(unit.getId(), "DISABLED");
			unit.setStatus("DISABLED");
			ctx.unitsDisabled++;
			log.info("DingTalk formal mapping disabled org unit: tenant={}({}) orgUnitId={} code={} name={} deptId={} "
					+ "(missing from DingTalk)", ctx.tenant.getCode(), ctx.tenant.getId(), unit.getId(), unit.getCode(),
					unit.getName(), unit.getDingDeptId());
		}
	}

	/** 只匹配已有用户；返回 null 表示不映射。 */
	private UUID resolveIamUser(Ctx ctx, DingTalkOrgUserInfo info) {
		User user = null;
		String via = null;
		if (StringUtils.hasText(info.getUnionId())) {
			FederatedIdentity identity = federatedIdentityMapper.findByProviderAndSubject(
					DingTalkClient.PROVIDER, info.getUnionId());
			if (identity != null) {
				user = userMapper.findById(identity.getUserId());
				via = "federated_identities(unionId=" + info.getUnionId() + ")";
				if (user == null) {
					log.warn("DingTalk formal mapping user lookup: tenant={}({}) step=match-iam-user dingUserid={} name={} "
									+ "unionId={} reason=federated identity points to missing IAM user {}",
							ctx.tenant.getCode(), ctx.tenant.getId(), info.getUserid(), info.getName(),
							info.getUnionId(), identity.getUserId());
				}
			}
		}
		if (user == null) {
			user = findByEmail(ctx, info, "email", info.getEmail());
			via = user == null ? null : "email=" + info.getEmail();
		}
		if (user == null && info.getOrgEmail() != null && !info.getOrgEmail().equalsIgnoreCase(
				Objects.toString(info.getEmail(), ""))) {
			user = findByEmail(ctx, info, "org_email", info.getOrgEmail());
			via = user == null ? null : "org_email=" + info.getOrgEmail();
		}
		if (user == null) {
			log.debug("DingTalk formal mapping: no IAM user for dingUserid={} name={} unionId={} email={} orgEmail={}",
					info.getUserid(), info.getName(), info.getUnionId(), info.getEmail(), info.getOrgEmail());
			return null;
		}
		if (UserTypes.isSystem(user)) {
			log.info("DingTalk formal mapping skipped user: tenant={}({}) dingUserid={} name={} iamUserId={} username={} via {} "
							+ "reason=IAM user is a system account and is never mapped to DingTalk departments",
					ctx.tenant.getCode(), ctx.tenant.getId(), info.getUserid(), info.getName(), user.getId(),
					user.getUsername(), via);
			return null;
		}
		if (!"ACTIVE".equals(user.getStatus())) {
			log.info("DingTalk formal mapping skipped user: tenant={}({}) dingUserid={} name={} iamUserId={} email={} via {} "
							+ "reason=IAM user status is {}",
					ctx.tenant.getCode(), ctx.tenant.getId(), info.getUserid(), info.getName(), user.getId(),
					user.getEmail(), via, user.getStatus());
			return null;
		}
		TenantMembership tm = tenantMembershipMapper.findByTenantIdAndUserId(ctx.tenant.getId(), user.getId());
		if (tm == null || !"ACTIVE".equals(tm.getStatus())) {
			log.info("DingTalk formal mapping skipped user: tenant={}({}) dingUserid={} name={} iamUserId={} email={} via {} "
							+ "reason=user is not an ACTIVE member of this tenant (tenant membership is never created by sync)",
					ctx.tenant.getCode(), ctx.tenant.getId(), info.getUserid(), info.getName(), user.getId(),
					user.getEmail(), via);
			return null;
		}
		return user.getId();
	}

	private User findByEmail(Ctx ctx, DingTalkOrgUserInfo info, String field, String email) {
		if (!StringUtils.hasText(email)) {
			return null;
		}
		try {
			return userMapper.findByEmail(email);
		}
		catch (AmbiguousEmailException ex) {
			log.warn("DingTalk formal mapping user lookup failed: tenant={}({}) step=match-iam-user-by-{} dingUserid={} name={} "
							+ "{}={} reason=email matches several IAM users: {}",
					ctx.tenant.getCode(), ctx.tenant.getId(), field, info.getUserid(), info.getName(), field, email,
					ex.describeMatches());
			return null;
		}
	}

	private void syncUserMemberships(Ctx ctx, DingTalkOrgUserInfo info, UUID userId, Set<Long> dingDeptIds) {
		Set<UUID> desired = new LinkedHashSet<>();
		for (Long deptId : dingDeptIds) {
			OrgUnit unit = ctx.resolved.get(deptId);
			if (unit != null && !ctx.isProtected(unit)) {
				desired.add(unit.getId());
			}
		}
		List<UserOrgMembership> existing = userOrgMembershipMapper.findByTenantIdAndUserId(ctx.tenant.getId(), userId);
		Set<UUID> existingUnitIds = new HashSet<>();
		boolean hasPrimary = false;
		for (UserOrgMembership m : existing) {
			existingUnitIds.add(m.getOrgUnitId());
			hasPrimary |= Boolean.TRUE.equals(m.getIsPrimary());
		}
		for (UUID unitId : desired) {
			if (existingUnitIds.contains(unitId)) {
				continue;
			}
			UserOrgMembership m = new UserOrgMembership();
			m.setTenantId(ctx.tenant.getId());
			m.setUserId(userId);
			m.setOrgUnitId(unitId);
			// 用户在本租户还没有主部门时，钉钉第一个部门作为主部门；已有主部门不改
			m.setIsPrimary(!hasPrimary);
			if (userOrgMembershipMapper.insertIfAbsent(m) > 0) {
				ctx.membershipsAdded++;
				hasPrimary = true;
			}
		}
		for (UserOrgMembership m : existing) {
			OrgUnit unit = ctx.unitsById.get(m.getOrgUnitId());
			if (unit == null || unit.getDingDeptId() == null || !isManaged(unit) || ctx.isProtected(unit)
					|| desired.contains(unit.getId())) {
				continue;
			}
			userOrgMembershipMapper.delete(ctx.tenant.getId(), userId, unit.getId());
			ctx.membershipsRemoved++;
			log.info("DingTalk formal mapping removed membership: tenant={}({}) dingUserid={} name={} iamUserId={} "
							+ "orgUnitId={} code={} (user no longer in DingTalk dept {})",
					ctx.tenant.getCode(), ctx.tenant.getId(), info.getUserid(), info.getName(), userId,
					unit.getId(), unit.getCode(), unit.getDingDeptId());
		}
	}

	private void syncLeader(Ctx ctx, Long deptId, OrgUnit unit, List<String> candidates, Map<String, UUID> dingToIam) {
		if (ctx.isProtected(unit)) {
			return;
		}
		UUID leader = null;
		String leaderDingUserid = null;
		for (String dingUserid : candidates) {
			UUID matched = dingToIam.get(dingUserid);
			if (matched != null) {
				leader = matched;
				leaderDingUserid = dingUserid;
				break;
			}
		}
		if (leader == null) {
			if (!candidates.isEmpty()) {
				log.info("DingTalk formal mapping: no IAM user matched for leaders of deptId={} name={} tenant={} "
								+ "candidates={}; keep leader_user_id={}",
						deptId, unit.getName(), ctx.tenant.getCode(), candidates, unit.getLeaderUserId());
			}
			return;
		}
		if (leader.equals(unit.getLeaderUserId())) {
			return;
		}
		if (!isManaged(unit) && unit.getLeaderUserId() != null) {
			// 手工部门已设负责人：不覆盖
			return;
		}
		orgUnitMapper.updateLeaderUserId(unit.getId(), leader);
		log.info("DingTalk formal mapping set leader: tenant={}({}) orgUnitId={} code={} name={} deptId={} "
						+ "leaderUserId={} (dingUserid={}, previous={})",
				ctx.tenant.getCode(), ctx.tenant.getId(), unit.getId(), unit.getCode(), unit.getName(), deptId,
				leader, leaderDingUserid, unit.getLeaderUserId());
		unit.setLeaderUserId(leader);
		ctx.leadersSet++;
	}

	/** 托管部门 = 同步自己建的（code = dd-&lt;ding_dept_id&gt;）；其余（手工建后被关联的）只追加不改结构。 */
	static boolean isManaged(OrgUnit unit) {
		return unit.getDingDeptId() != null
				&& (MANAGED_CODE_PREFIX + unit.getDingDeptId()).equals(unit.getCode());
	}

	private static OrgUnit copy(OrgUnit src) {
		OrgUnit c = new OrgUnit();
		c.setName(src.getName());
		c.setParentId(src.getParentId());
		c.setPath(src.getPath());
		c.setDepth(src.getDepth());
		c.setSortOrder(src.getSortOrder());
		c.setStatus(src.getStatus());
		return c;
	}

	/**
	 * @param linkSuggestions 同名手工部门的“建议关联”（未写库），格式：{@code 手工部门path(id) ~ 钉钉 dept_id 名称}
	 */
	public record MappingStats(int unitsCreated, int unitsUpdated, int unitsDisabled, int unitsSkipped,
			int usersMatched, int usersUnmatched, int membershipsAdded, int membershipsRemoved, int leadersSet,
			List<String> linkSuggestions) {
	}

	private static final class Ctx {
		private final Tenant tenant;
		private final Map<UUID, OrgUnit> unitsById = new HashMap<>();
		private final Map<Long, OrgUnit> unitsByDingDeptId = new HashMap<>();
		private final Map<String, List<OrgUnit>> unboundByName = new HashMap<>();
		private final Set<String> usedCodes = new HashSet<>();
		/** 本次已解析的 钉钉 dept_id → 正式部门。 */
		private final Map<Long, OrgUnit> resolved = new HashMap<>();
		private int unitsCreated;
		private int unitsUpdated;
		private int unitsDisabled;
		/** 同名手工部门的建议关联（只记录，不写库）。 */
		private final List<String> linkSuggestions = new ArrayList<>();
		private int unitsSkipped;
		private int usersMatched;
		private int usersUnmatched;
		private int membershipsAdded;
		private int membershipsRemoved;
		private int leadersSet;
		/** 管理台导入的受保护部门 id。 */
		private final Set<UUID> protectedUnitIds = new HashSet<>();

		private Ctx(Tenant tenant) {
			this.tenant = tenant;
		}

		private boolean isProtected(OrgUnit unit) {
			return unit != null && protectedUnitIds.contains(unit.getId());
		}
	}
}
