package com.iam.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.iam.client.DingTalkClient;
import com.iam.common.BusinessException;
import com.iam.common.EmailNormalizer;
import com.iam.config.DingTalkProperties;
import com.iam.config.PostgresAdvisoryLock;
import com.iam.domain.DingTalkMirrorDept;
import com.iam.domain.DingTalkMirrorMembership;
import com.iam.domain.DingTalkMirrorUser;
import com.iam.domain.DingTalkOrgImportBatch;
import com.iam.domain.DingTalkOrgImportMember;
import com.iam.domain.DingTalkOrgImportPendingChange;
import com.iam.domain.DingTalkOrgImportUnit;
import com.iam.domain.DingTalkOrgSyncRun;
import com.iam.domain.IdentitySubjectLink;
import com.iam.domain.OrgUnit;
import com.iam.domain.Tenant;
import com.iam.domain.User;
import com.iam.domain.UserOrgMembership;
import com.iam.dto.DingTalkOrgChangeActionRequest;
import com.iam.dto.DingTalkOrgImportRequest;
import com.iam.dto.DingTalkOrgImportResultResponse;
import com.iam.dto.DingTalkOrgTreeResponse;
import com.iam.dto.OrgUnitCreateRequest;
import com.iam.dto.OrgUnitResponse;
import com.iam.dto.OrgUnitUpdateRequest;
import com.iam.dto.PageResponse;
import com.iam.mapper.DingTalkOrgImportMapper;
import com.iam.mapper.DingTalkOrgSyncRunMapper;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import com.iam.security.AuthContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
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
 * 管理台「钉钉导入组织架构」：从钉钉镜像表（上次同步的快照）挑部门和人，导入到某个租户的正式组织架构。
 * <ul>
 *   <li>只读镜像表，绝不调用钉钉接口。</li>
 *   <li>部门可改名、可选上级（已有 IAM 部门 / 本次一起导入的部门 / 顶级），也可并入已有 IAM 部门。</li>
 *   <li>人：按 unionId / 邮箱关联已有 IAM 用户；没有则用初始密码新建（不发邮件、不分配应用、不授予角色）。</li>
 *   <li>导入的部门受保护：自动同步不改其名称、层级、成员和负责人；钉钉侧变化记为「待确认变更」由管理员处理。</li>
 * </ul>
 * 同一时刻只允许一个导入 / 变更处理 / 变更检测 / 正式映射（共用 PostgreSQL 事务级咨询锁
 * {@link PostgresAdvisoryLock#LOCK_DINGTALK_ORG_IMPORT}），且钉钉同步进行中时不导入。
 */
@Slf4j
@Service
public class DingTalkOrgImportService {

	/** 导入 / 处理待确认变更 / 变更检测 / 正式映射共用的跨副本互斥锁。 */
	public static final long LOCK_DINGTALK_ORG_IMPORT = PostgresAdvisoryLock.LOCK_DINGTALK_ORG_IMPORT;
	public static final String CODE_PREFIX = "dti-";
	static final int MAX_NAME = 128;

	private static final ObjectMapper JSON = new ObjectMapper()
			.registerModule(new JavaTimeModule())
			.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

	private final DingTalkOrgImportMapper mapper;
	private final DingTalkOrgSyncRunMapper syncRunMapper;
	private final OrgUnitMapper orgUnitMapper;
	private final UserMapper userMapper;
	private final UserOrgMembershipMapper userOrgMembershipMapper;
	private final OrgUnitService orgUnitService;
	private final OrgUnitMemberService orgUnitMemberService;
	private final TenantService tenantService;
	private final DingTalkOrgImportUserResolver userResolver;
	private final DingTalkOrgImportChangeDetector changeDetector;
	private final AdminAuditService adminAuditService;
	private final PostgresAdvisoryLock advisoryLock;
	private final DingTalkProperties properties;
	private final TransactionTemplate tx;

	public DingTalkOrgImportService(DingTalkOrgImportMapper mapper, DingTalkOrgSyncRunMapper syncRunMapper,
			OrgUnitMapper orgUnitMapper, UserMapper userMapper, UserOrgMembershipMapper userOrgMembershipMapper,
			OrgUnitService orgUnitService, OrgUnitMemberService orgUnitMemberService, TenantService tenantService,
			DingTalkOrgImportUserResolver userResolver, DingTalkOrgImportChangeDetector changeDetector,
			AdminAuditService adminAuditService, PostgresAdvisoryLock advisoryLock, DingTalkProperties properties,
			PlatformTransactionManager transactionManager) {
		this.mapper = mapper;
		this.syncRunMapper = syncRunMapper;
		this.orgUnitMapper = orgUnitMapper;
		this.userMapper = userMapper;
		this.userOrgMembershipMapper = userOrgMembershipMapper;
		this.orgUnitService = orgUnitService;
		this.orgUnitMemberService = orgUnitMemberService;
		this.tenantService = tenantService;
		this.userResolver = userResolver;
		this.changeDetector = changeDetector;
		this.adminAuditService = adminAuditService;
		this.advisoryLock = advisoryLock;
		this.properties = properties;
		this.tx = new TransactionTemplate(transactionManager);
	}

	// =====================================================================
	// 左侧组织树（只读镜像）
	// =====================================================================

	public DingTalkOrgTreeResponse tree(UUID tenantId) {
		tenantService.requireTenant(tenantId);
		DingTalkOrgTreeResponse resp = new DingTalkOrgTreeResponse();
		resp.setTenantId(tenantId);
		DingTalkOrgSyncRun lastOk = syncRunMapper.findLatestByStatus("SUCCESS");
		resp.setSnapshotAt(lastOk == null ? null : lastOk.getFinishedAt());

		List<DingTalkMirrorDept> depts = mapper.findMirrorDepts(false);
		List<DingTalkMirrorMembership> memberships = mapper.findMirrorMemberships(null);
		List<DingTalkMirrorUser> users = mapper.findMirrorUsers(null);

		Map<Long, Integer> directCounts = new HashMap<>();
		Map<String, List<Long>> userDepts = new HashMap<>();
		Map<String, List<Long>> userLeaderDepts = new HashMap<>();
		for (DingTalkMirrorMembership m : memberships) {
			directCounts.merge(m.getDingDeptId(), 1, Integer::sum);
			userDepts.computeIfAbsent(m.getDingUserid(), k -> new ArrayList<>()).add(m.getDingDeptId());
			if (Boolean.TRUE.equals(m.getIsLeader())) {
				userLeaderDepts.computeIfAbsent(m.getDingUserid(), k -> new ArrayList<>()).add(m.getDingDeptId());
			}
		}
		Map<Long, DingTalkOrgImportUnit> imported = mapper.findUnits(tenantId).stream()
				.collect(Collectors.toMap(DingTalkOrgImportUnit::getDingDeptId, Function.identity(), (a, b) -> a));
		for (DingTalkMirrorDept d : depts) {
			DingTalkOrgTreeResponse.Dept node = new DingTalkOrgTreeResponse.Dept();
			node.setDingDeptId(d.getDingDeptId());
			node.setParentDingDeptId(d.getParentDingDeptId());
			node.setName(d.getName());
			node.setOrder(d.getDeptOrder());
			node.setDirectUserCount(directCounts.getOrDefault(d.getDingDeptId(), 0));
			DingTalkOrgImportUnit iu = imported.get(d.getDingDeptId());
			if (iu != null) {
				node.setImportedOrgUnitId(iu.getOrgUnitId());
				node.setImportedOrgUnitName(iu.getOrgUnitName());
				node.setImportedOrgUnitPath(iu.getOrgUnitPath());
			}
			resp.getDepts().add(node);
		}
		fillLinkedUnits(resp.getDepts());

		Map<String, DingTalkOrgTreeResponse.UserNode> nodes = new LinkedHashMap<>();
		Map<String, User> matched = matchIamUsers(users, resp, nodes);
		Set<UUID> inTenant = matched.isEmpty() ? Set.of()
				: new HashSet<>(mapper.findActiveTenantMemberIds(tenantId,
						matched.values().stream().map(User::getId).collect(Collectors.toSet())));
		for (DingTalkMirrorUser u : users) {
			DingTalkOrgTreeResponse.UserNode node = findOrCreateUserNode(resp, nodes, u);
			node.setDeptIds(userDepts.getOrDefault(u.getDingUserid(), List.of()));
			node.setLeaderDeptIds(userLeaderDepts.getOrDefault(u.getDingUserid(), List.of()));
			User iam = matched.get(u.getDingUserid());
			if (iam != null) {
				node.setIamUserId(iam.getId());
				node.setIamDisplayName(iam.getDisplayName());
				node.setIamEmail(iam.getEmail());
				node.setIamStatus(iam.getStatus());
				node.setInTenant(inTenant.contains(iam.getId()));
			}
		}
		return resp;
	}

	/** 一次查出所有已写 ding_dept_id 的 IAM 部门（不逐个部门查询）。 */
	private void fillLinkedUnits(List<DingTalkOrgTreeResponse.Dept> depts) {
		Map<Long, OrgUnit> byDept = new HashMap<>();
		for (OrgUnit unit : mapper.findOrgUnitsWithDingDeptId()) {
			byDept.putIfAbsent(unit.getDingDeptId(), unit);
		}
		for (DingTalkOrgTreeResponse.Dept d : depts) {
			OrgUnit linked = byDept.get(d.getDingDeptId());
			if (linked != null) {
				d.setLinkedOrgUnitId(linked.getId());
				d.setLinkedOrgUnitName(linked.getName());
				d.setLinkedOrgUnitTenantId(linked.getTenantId());
			}
		}
	}

	private static DingTalkOrgTreeResponse.UserNode findOrCreateUserNode(DingTalkOrgTreeResponse resp,
			Map<String, DingTalkOrgTreeResponse.UserNode> nodes, DingTalkMirrorUser u) {
		DingTalkOrgTreeResponse.UserNode existing = nodes.get(u.getDingUserid());
		if (existing != null) {
			return existing;
		}
		DingTalkOrgTreeResponse.UserNode node = new DingTalkOrgTreeResponse.UserNode();
		node.setDingUserid(u.getDingUserid());
		node.setName(u.getName());
		node.setTitle(u.getTitle());
		node.setEmail(u.getEmail());
		node.setOrgEmail(u.getOrgEmail());
		node.setHasUnionId(StringUtils.hasText(u.getUnionId()));
		resp.getUsers().add(node);
		nodes.put(u.getDingUserid(), node);
		return node;
	}

	/**
	 * 批量匹配：unionId（federated_identities）优先，其次邮箱 / 企业邮箱（唯一命中才算）。
	 * 同时标出导入后是否有钉钉登录：按邮箱命中的已有账号<b>不会</b>被绑定钉钉登录。
	 */
	private Map<String, User> matchIamUsers(List<DingTalkMirrorUser> users, DingTalkOrgTreeResponse resp,
			Map<String, DingTalkOrgTreeResponse.UserNode> nodes) {
		Map<String, User> out = new HashMap<>();
		Set<String> unionIds = users.stream().map(DingTalkMirrorUser::getUnionId).filter(StringUtils::hasText)
				.collect(Collectors.toSet());
		Map<String, UUID> byUnion = unionIds.isEmpty() ? Map.of()
				: mapper.findIdentityLinks(DingTalkClient.PROVIDER, unionIds).stream()
						.collect(Collectors.toMap(IdentitySubjectLink::getSubject, IdentitySubjectLink::getUserId, (a, b) -> a));
		Set<String> emails = new HashSet<>();
		for (DingTalkMirrorUser u : users) {
			emails.addAll(DingTalkOrgImportUserResolver.candidateEmails(u));
		}
		Map<String, List<User>> byEmail = new HashMap<>();
		for (List<String> chunk : chunks(emails, 500)) {
			for (User user : mapper.findUsersByEmails(chunk)) {
				byEmail.computeIfAbsent(EmailNormalizer.normalize(user.getEmail()), k -> new ArrayList<>()).add(user);
			}
		}
		Map<UUID, User> byId = new HashMap<>();
		Set<UUID> unionUserIds = new HashSet<>(byUnion.values());
		for (List<UUID> chunk : chunks(unionUserIds, 500)) {
			for (User user : mapper.findUsersByIds(chunk)) {
				byId.put(user.getId(), user);
			}
		}
		for (DingTalkMirrorUser u : users) {
			DingTalkOrgTreeResponse.UserNode node = findOrCreateUserNode(resp, nodes, u);
			UUID viaUnion = StringUtils.hasText(u.getUnionId()) ? byUnion.get(u.getUnionId()) : null;
			if (viaUnion != null && byId.containsKey(viaUnion)) {
				out.put(u.getDingUserid(), byId.get(viaUnion));
				node.setMatchedBy("unionId");
				continue;
			}
			for (String email : DingTalkOrgImportUserResolver.candidateEmails(u)) {
				List<User> hits = byEmail.getOrDefault(email, List.of());
				if (hits.size() > 1) {
					node.setProblem("邮箱 " + email + " 对应多个 IAM 用户");
					break;
				}
				if (hits.size() == 1) {
					out.put(u.getDingUserid(), hits.get(0));
					node.setMatchedBy("email");
					break;
				}
			}
			if (out.get(u.getDingUserid()) == null && node.getProblem() == null
					&& DingTalkOrgImportUserResolver.candidateEmails(u).isEmpty()) {
				node.setProblem("钉钉里没有邮箱，无法新建 IAM 账号");
			}
		}
		return out;
	}

	private static <T> List<List<T>> chunks(Collection<T> items, int size) {
		List<List<T>> out = new ArrayList<>();
		List<T> cur = new ArrayList<>();
		for (T t : items) {
			cur.add(t);
			if (cur.size() >= size) {
				out.add(cur);
				cur = new ArrayList<>();
			}
		}
		if (!cur.isEmpty()) {
			out.add(cur);
		}
		return out;
	}

	// =====================================================================
	// 确认导入
	// =====================================================================

	public DingTalkOrgImportResultResponse importSelection(DingTalkOrgImportRequest request) {
		UUID operator = AuthContext.getUserId();
		Tenant tenant = tenantService.requireTenant(request.getTenantId());
		// 统一初始密码先校验强度（写任何东西之前，包括导入记录）
		rejectWeakPassword("import", tenant, request.getInitialPassword());
		DingTalkOrgImportBatch batch = new DingTalkOrgImportBatch();
		batch.setId(UUID.randomUUID());
		batch.setTenantId(tenant.getId());
		batch.setOperatorUserId(operator);
		batch.setOperatorName(operatorName(operator));
		batch.setStatus("RUNNING");
		batch.setStartedAt(OffsetDateTime.now());
		mapper.insertBatch(batch);
		try {
			DingTalkOrgImportResultResponse result = tx.execute(status -> doImport(request, tenant, batch, operator));
			batch.setStatus("SUCCESS");
			batch.setFinishedAt(OffsetDateTime.now());
			batch.setDetail(toJson(Map.of("units", result.getUnits(), "users", result.getUsers())));
			mapper.updateBatch(batch);
			result.setBatch(mapper.findBatch(batch.getId()));
			log.info("DingTalk org import finished: operator={} ({}) tenant={}({}) batch={} unitsCreated={} unitsLinked={} "
							+ "usersCreated={} usersLinked={} usersSkipped={} membershipsAdded={}",
					operator, batch.getOperatorName(), tenant.getCode(), tenant.getId(), batch.getId(),
					batch.getUnitsCreated(), batch.getUnitsLinked(), batch.getUsersCreated(), batch.getUsersLinked(),
					batch.getUsersSkipped(), batch.getMembershipsAdded());
			return result;
		}
		catch (RuntimeException ex) {
			log.error("DingTalk org import failed (all changes rolled back): operator={} ({}) tenant={}({}) batch={} "
							+ "step=import units={} reason={}",
					operator, batch.getOperatorName(), tenant.getCode(), tenant.getId(), batch.getId(),
					request.getUnits() == null ? 0 : request.getUnits().size(), ex.getMessage(),
					ex instanceof BusinessException ? null : ex);
			DingTalkOrgImportBatch failed = new DingTalkOrgImportBatch();
			failed.setId(batch.getId());
			failed.setStatus("FAILED");
			failed.setFinishedAt(OffsetDateTime.now());
			failed.setUnitsCreated(0);
			failed.setUnitsLinked(0);
			failed.setUsersCreated(0);
			failed.setUsersLinked(0);
			failed.setUsersSkipped(0);
			failed.setMembershipsAdded(0);
			failed.setErrorMessage(trim(ex.getMessage()));
			mapper.updateBatch(failed);
			throw ex;
		}
	}

	private DingTalkOrgImportResultResponse doImport(DingTalkOrgImportRequest request, Tenant tenant,
			DingTalkOrgImportBatch batch, UUID operator) {
		acquireLockOrReject("import", tenant);
		List<DingTalkOrgImportRequest.Unit> ordered = validateAndOrder(request, tenant);
		boolean anyCreate = false;
		DingTalkOrgImportResultResponse result = new DingTalkOrgImportResultResponse();
		Map<Long, OrgUnit> resolvedByDept = new HashMap<>();
		int unitsCreated = 0;
		int unitsLinked = 0;
		int usersCreated = 0;
		int usersLinked = 0;
		int usersSkipped = 0;
		int membershipsAdded = 0;
		Map<String, DingTalkOrgImportUserResolver.Outcome> resolvedUsers = new HashMap<>();

		for (DingTalkOrgImportRequest.Unit u : ordered) {
			if (Boolean.TRUE.equals(u.getManual())) {
				int[] added = importManualUnit(tenant, u, request.getInitialPassword(), resolvedByDept, resolvedUsers, result);
				unitsCreated++;
				usersCreated += added[0];
				usersLinked += added[1];
				usersSkipped += added[2];
				membershipsAdded += added[3];
				if (added[4] == 1) {
					anyCreate = true;
				}
				continue;
			}
			DingTalkMirrorDept dept = mapper.findMirrorDept(u.getDingDeptId());
			DingTalkOrgImportResultResponse.UnitResult ur = new DingTalkOrgImportResultResponse.UnitResult();
			ur.setDingDeptId(dept.getDingDeptId());
			ur.setDingName(dept.getName());
			OrgUnit unit;
			DingTalkOrgImportUnit existing = mapper.findUnitByDingDept(tenant.getId(), dept.getDingDeptId());
			if (existing != null) {
				unit = orgUnitMapper.findById(existing.getOrgUnitId());
				ur.setAction("REUSED");
				if (Boolean.TRUE.equals(existing.getProtectedUnit())) {
					ur.setNote("该钉钉部门之前已导入为「" + unit.getName() + "」，本次只补充人员，不改名称/层级");
				}
				else {
					// 之前停止跟踪过（如 LINK 部门应用了「钉钉部门撤销」）：重新导入 = 恢复跟踪，基线按当前快照
					mapper.updateUnitTracking(unit.getId(), true, dept.getName(), dept.getParentDingDeptId(), "ACTIVE");
					ur.setNote("该钉钉部门之前已导入为「" + unit.getName() + "」（已停止跟踪），本次恢复跟踪并补充人员");
					log.info("DingTalk org import resumed tracking: operator={} tenant={}({}) orgUnitId={} dingDeptId={}",
							operator, tenant.getCode(), tenant.getId(), unit.getId(), dept.getDingDeptId());
				}
				unitsLinked++;
			}
			else if (DingTalkOrgImportRequest.MODE_LINK.equals(mode(u))) {
				unit = orgUnitMapper.findById(u.getTargetOrgUnitId());
				ur.setAction("LINKED");
				ur.setDingDeptIdRecorded(recordDingDeptId(tenant, unit, dept));
				insertImportUnit(tenant, unit, dept, DingTalkOrgImportUnit.MODE_LINKED, batch, operator);
				unitsLinked++;
			}
			else {
				OrgUnit parent = u.getParentDingDeptId() != null ? resolvedByDept.get(u.getParentDingDeptId())
						: u.getParentOrgUnitId() == null ? null : orgUnitMapper.findById(u.getParentOrgUnitId());
				OrgUnitCreateRequest create = new OrgUnitCreateRequest();
				create.setCode(uniqueCode(tenant.getId(), dept.getDingDeptId()));
				create.setName(nameOf(u, dept));
				create.setParentId(parent == null ? null : parent.getId());
				create.setSortOrder(dept.getDeptOrder() == null ? 0 : dept.getDeptOrder());
				OrgUnitResponse created = orgUnitService.create(tenant.getId(), create);
				unit = orgUnitMapper.findById(created.getId());
				ur.setAction("CREATED");
				ur.setDingDeptIdRecorded(recordDingDeptId(tenant, unit, dept));
				insertImportUnit(tenant, unit, dept, DingTalkOrgImportUnit.MODE_CREATED, batch, operator);
				unitsCreated++;
				log.info("DingTalk org import created org unit: operator={} tenant={}({}) orgUnitId={} code={} name={} "
								+ "path={} dingDeptId={} dingName={} parent={}",
						operator, tenant.getCode(), tenant.getId(), unit.getId(), unit.getCode(), unit.getName(),
						unit.getPath(), dept.getDingDeptId(), dept.getName(), parent == null ? null : parent.getPath());
			}
			resolvedByDept.put(dept.getDingDeptId(), unit);
			ur.setOrgUnitId(unit.getId());
			ur.setName(unit.getName());
			ur.setPath(unit.getPath());
			result.getUnits().add(ur);

			// 人员：选中的导入；部门里没选的记为「未导入」（以后不提示为新成员）
			List<String> selected = u.getDingUserids() == null ? List.of()
					: u.getDingUserids().stream().filter(StringUtils::hasText).distinct().toList();
			Map<String, DingTalkMirrorUser> mirrorUsers = selected.isEmpty() ? Map.of()
					: mapper.findMirrorUsers(selected).stream()
							.collect(Collectors.toMap(DingTalkMirrorUser::getDingUserid, Function.identity(), (a, b) -> a));
			for (String userid : selected) {
				DingTalkOrgImportResultResponse.UserResult r = new DingTalkOrgImportResultResponse.UserResult();
				r.setDingUserid(userid);
				r.setDingDeptId(dept.getDingDeptId());
				r.setOrgUnitId(unit.getId());
				DingTalkMirrorUser ding = mirrorUsers.get(userid);
				if (ding == null || !"ACTIVE".equals(ding.getStatus())) {
					r.setAction(DingTalkOrgImportUserResolver.SKIPPED);
					r.setReason("钉钉快照里没有此人或已离职");
					usersSkipped++;
					result.getUsers().add(r);
					log.warn("DingTalk org import skipped user: operator={} tenant={}({}) dingUserid={} dingDeptId={} "
									+ "step=load-mirror-user reason=not in DingTalk snapshot or DISABLED",
							operator, tenant.getCode(), tenant.getId(), userid, dept.getDingDeptId());
					continue;
				}
				r.setName(ding.getName());
				DingTalkOrgImportUserResolver.Outcome outcome = resolvedUsers.get(userid);
				if (outcome == null) {
					outcome = userResolver.resolve(tenant.getId(), tenant.getCode(), ding, request.getInitialPassword());
					resolvedUsers.put(userid, outcome);
					if (DingTalkOrgImportUserResolver.CREATED.equals(outcome.action())) {
						usersCreated++;
						anyCreate = true;
					}
					else if (DingTalkOrgImportUserResolver.LINKED.equals(outcome.action())) {
						usersLinked++;
					}
				}
				r.setAction(outcome.action());
				r.setReason(outcome.reason());
				r.setIamUserId(outcome.userId());
				r.setEmail(outcome.email());
				if (outcome.skipped()) {
					usersSkipped++;
					mapper.upsertMember(member(unit.getId(), userid, null, false));
				}
				else {
					boolean added = addMembership(tenant.getId(), unit.getId(), outcome.userId());
					if (added) {
						membershipsAdded++;
						r.setMembershipAdded(true);
					}
					DingTalkOrgImportMember m = member(unit.getId(), userid, outcome.userId(), true);
					m.setMembershipAdded(added);
					mapper.upsertMember(m);
				}
				result.getUsers().add(r);
			}
			for (DingTalkMirrorMembership m : mapper.findMirrorMemberships(List.of(dept.getDingDeptId()))) {
				if (!selected.contains(m.getDingUserid())) {
					mapper.insertMemberIfAbsent(member(unit.getId(), m.getDingUserid(), null, false));
				}
			}
		}
		batch.setUnitsCreated(unitsCreated);
		batch.setUnitsLinked(unitsLinked);
		batch.setUsersCreated(usersCreated);
		batch.setUsersLinked(usersLinked);
		batch.setUsersSkipped(usersSkipped);
		batch.setMembershipsAdded(membershipsAdded);
		if (anyCreate) {
			log.info("DingTalk org import: {} IAM user(s) created, each with its own random initial password (returned to "
					+ "the admin in the import result only); no activation/notification email was sent. operator={} tenant={}",
					usersCreated, operator, tenant.getCode());
		}
		return result;
	}

	/** 校验请求并按「上级先处理」排序；任何不合法直接 400（此时还没写库）。 */
	List<DingTalkOrgImportRequest.Unit> validateAndOrder(DingTalkOrgImportRequest request, Tenant tenant) {
		if (syncRunning()) {
			throw reject("import", "check-sync-running", tenant, "钉钉组织同步正在进行中，请等同步结束后再导入");
		}
		Map<Long, DingTalkOrgImportRequest.Unit> byDept = new LinkedHashMap<>();
		for (DingTalkOrgImportRequest.Unit u : request.getUnits()) {
			if (u.getDingDeptId() == null) {
				throw reject("import", "validate", tenant, "导入预览缺少部门编号");
			}
			if (byDept.put(u.getDingDeptId(), u) != null) {
				throw reject("import", "validate", tenant, "部门 " + u.getDingDeptId() + " 在预览里出现了两次");
			}
			if (Boolean.TRUE.equals(u.getManual())) {
				if (!DingTalkOrgImportRequest.MODE_CREATE.equals(mode(u))) {
					throw reject("import", "validate", tenant, "新加的部门只能新建，不能并入");
				}
				String manualName = StringUtils.hasText(u.getName()) ? u.getName().trim() : "";
				if (!StringUtils.hasText(manualName)) {
					throw reject("import", "validate", tenant, "新加的部门需要填写名称");
				}
				if (manualName.length() > MAX_NAME) {
					throw reject("import", "validate", tenant, "部门名称超过 " + MAX_NAME + " 个字符: " + manualName);
				}
				if (u.getParentDingDeptId() != null && u.getParentOrgUnitId() != null) {
					throw reject("import", "validate", tenant, "「" + manualName + "」的上级只能选一个");
				}
				if (u.getParentOrgUnitId() != null) {
					OrgUnit parent = orgUnitMapper.findById(u.getParentOrgUnitId());
					if (parent == null || !tenant.getId().equals(parent.getTenantId()) || !"ACTIVE".equals(parent.getStatus())) {
						throw reject("import", "validate", tenant, "「" + manualName + "」的上级部门不存在、已停用或不属于该租户");
					}
				}
				continue;
			}
			String mode = mode(u);
			if (!DingTalkOrgImportRequest.MODE_CREATE.equals(mode) && !DingTalkOrgImportRequest.MODE_LINK.equals(mode)) {
				throw reject("import", "validate", tenant, "不支持的导入方式: " + u.getMode());
			}
			DingTalkMirrorDept dept = mapper.findMirrorDept(u.getDingDeptId());
			if (dept == null || !"ACTIVE".equals(dept.getStatus())) {
				throw reject("import", "validate", tenant,
						"钉钉部门 " + u.getDingDeptId() + " 不在当前快照里（可能已删除），请刷新快照后重试");
			}
			if (dept.getDingDeptId() == DingTalkClient.ROOT_DEPT_ID && DingTalkOrgImportRequest.MODE_CREATE.equals(mode)
					&& mapper.findUnitByDingDept(tenant.getId(), dept.getDingDeptId()) == null && !StringUtils.hasText(u.getName())) {
				throw reject("import", "validate", tenant, "导入钉钉根部门（企业本身）时请填写 IAM 部门名称");
			}
			DingTalkOrgImportUnit already = mapper.findUnitByDingDept(tenant.getId(), u.getDingDeptId());
			if (already != null) {
				if (!"ACTIVE".equals(already.getOrgUnitStatus())) {
					throw reject("import", "validate", tenant, "钉钉部门「" + dept.getName() + "」之前已导入为 IAM 部门「"
							+ already.getOrgUnitName() + "」，但该部门已停用；请先在「组织部门架构」里启用它再导入人员");
				}
				continue; // 已导入过：复用，不再校验名称/上级
			}
			if (DingTalkOrgImportRequest.MODE_CREATE.equals(mode)) {
				OrgUnit sameSource = sameTenantUnitForDept(tenant, dept.getDingDeptId());
				if (sameSource != null) {
					throw reject("import", "validate", tenant, "租户里已有对应钉钉部门「" + dept.getName() + "」的 IAM 部门「"
							+ sameSource.getName() + "」(" + sameSource.getCode() + ")；请改用「并入已有 IAM 部门」选它，"
							+ "不要再新建一个同源部门");
				}
			}
			if (DingTalkOrgImportRequest.MODE_LINK.equals(mode)) {
				OrgUnit target = u.getTargetOrgUnitId() == null ? null : orgUnitMapper.findById(u.getTargetOrgUnitId());
				if (target == null || !tenant.getId().equals(target.getTenantId())) {
					throw reject("import", "validate", tenant, "「" + dept.getName() + "」要并入的 IAM 部门不存在或不属于该租户");
				}
				if (!"ACTIVE".equals(target.getStatus())) {
					throw reject("import", "validate", tenant, "「" + dept.getName() + "」要并入的 IAM 部门「" + target.getName() + "」已停用");
				}
				DingTalkOrgImportUnit taken = mapper.findUnit(target.getId());
				if (taken != null) {
					throw reject("import", "validate", tenant, "IAM 部门「" + target.getName() + "」已对应钉钉部门 "
							+ taken.getDingDeptId() + "，一个 IAM 部门只能对应一个钉钉部门");
				}
			}
			else {
				String name = nameOf(u, dept);
				if (name.length() > MAX_NAME) {
					throw reject("import", "validate", tenant, "部门名称超过 " + MAX_NAME + " 个字符: " + name);
				}
				if (u.getParentDingDeptId() != null && u.getParentOrgUnitId() != null) {
					throw reject("import", "validate", tenant, "「" + name + "」的上级只能选一个（已有 IAM 部门或本次导入的部门）");
				}
				if (u.getParentOrgUnitId() != null) {
					OrgUnit parent = orgUnitMapper.findById(u.getParentOrgUnitId());
					if (parent == null || !tenant.getId().equals(parent.getTenantId())) {
						throw reject("import", "validate", tenant, "「" + name + "」的上级部门不存在或不属于该租户");
					}
					if (!"ACTIVE".equals(parent.getStatus())) {
						throw reject("import", "validate", tenant, "「" + name + "」的上级部门「" + parent.getName() + "」已停用");
					}
				}
			}
		}
		// 拓扑排序：parentDingDeptId 必须在本次请求里，且不能成环
		for (DingTalkOrgImportRequest.Unit u : byDept.values()) {
			if (u.getParentDingDeptId() != null && !byDept.containsKey(u.getParentDingDeptId())) {
				throw reject("import", "validate", tenant,
						"钉钉部门 " + u.getDingDeptId() + " 的上级（钉钉部门 " + u.getParentDingDeptId() + "）不在本次导入里");
			}
		}
		List<DingTalkOrgImportRequest.Unit> ordered = new ArrayList<>();
		Set<Long> done = new HashSet<>();
		while (ordered.size() < byDept.size()) {
			boolean progressed = false;
			for (DingTalkOrgImportRequest.Unit u : byDept.values()) {
				if (done.contains(u.getDingDeptId())) {
					continue;
				}
				if (u.getParentDingDeptId() == null || done.contains(u.getParentDingDeptId())) {
					ordered.add(u);
					done.add(u.getDingDeptId());
					progressed = true;
				}
			}
			if (!progressed) {
				throw reject("import", "validate", tenant, "导入预览里的部门上级关系成环，请检查");
			}
		}
		return ordered;
	}

	/**
	 * 同租户里已对应这个钉钉部门的 IAM 部门：正式映射的托管部门 dd-&lt;id&gt;，或已写了该 ding_dept_id 的部门。
	 */
	private OrgUnit sameTenantUnitForDept(Tenant tenant, Long dingDeptId) {
		OrgUnit managed = orgUnitMapper.findByTenantIdAndCode(tenant.getId(),
				DingTalkOrgFormalMappingService.MANAGED_CODE_PREFIX + dingDeptId);
		if (managed != null) {
			return managed;
		}
		OrgUnit linked = orgUnitMapper.findByDingDeptId(dingDeptId);
		return linked != null && tenant.getId().equals(linked.getTenantId()) ? linked : null;
	}

	/**
	 * 只在正式映射租户（默认 demo）里写 org_units.ding_dept_id（全局唯一）：写在别的租户会让正式映射以后
	 * 因 "deptId already linked in another tenant" 跳过该部门及其下级。来源钉钉部门始终记在 dingtalk_org_import_units。
	 */
	private boolean recordDingDeptId(Tenant tenant, OrgUnit unit, DingTalkMirrorDept dept) {
		if (unit.getDingDeptId() != null) {
			return Objects.equals(unit.getDingDeptId(), dept.getDingDeptId());
		}
		String formalTenant = properties == null ? null : properties.getOrgSyncFormalTenantCode();
		if (!StringUtils.hasText(formalTenant) || !formalTenant.trim().equals(tenant.getCode())) {
			log.info("DingTalk org import: not writing org_units.ding_dept_id={} for org unit {} because tenant {} is not "
							+ "the formal-mapping tenant {}; source dept is kept in dingtalk_org_import_units only",
					dept.getDingDeptId(), unit.getId(), tenant.getCode(), formalTenant);
			return false;
		}
		OrgUnit elsewhere = orgUnitMapper.findByDingDeptId(dept.getDingDeptId());
		if (elsewhere != null) {
			log.info("DingTalk org import: dingDeptId={} already linked to org unit {} (tenant {}); source dept is kept "
							+ "in dingtalk_org_import_units only. tenant={} orgUnitId={}",
					dept.getDingDeptId(), elsewhere.getId(), elsewhere.getTenantId(), tenant.getCode(), unit.getId());
			return false;
		}
		orgUnitMapper.updateDingDeptId(unit.getId(), dept.getDingDeptId());
		return true;
	}

	private void insertImportUnit(Tenant tenant, OrgUnit unit, DingTalkMirrorDept dept, String mode,
			DingTalkOrgImportBatch batch, UUID operator) {
		DingTalkOrgImportUnit row = new DingTalkOrgImportUnit();
		row.setOrgUnitId(unit.getId());
		row.setTenantId(tenant.getId());
		row.setDingDeptId(dept.getDingDeptId());
		row.setImportMode(mode);
		row.setDingName(dept.getName());
		row.setDingParentDeptId(dept.getParentDingDeptId());
		row.setDingStatus("ACTIVE");
		row.setProtectedUnit(true);
		row.setBatchId(batch.getId());
		row.setImportedBy(operator);
		mapper.insertUnit(row);
		adminAuditService.record("dingtalk_org_import_units", unit.getId(), AdminAuditService.CREATE, null,
				AdminAuditService.snapshot("orgUnitId", unit.getId(), "orgUnitName", unit.getName(),
						"orgUnitPath", unit.getPath(), "tenantId", tenant.getId(), "dingDeptId", dept.getDingDeptId(),
						"dingName", dept.getName(), "mode", mode, "protected", true, "batchId", batch.getId()));
	}

	/** 已是成员返回 false；否则加入（用户在本租户还没有主部门时设为主部门）。 */
	private boolean addMembership(UUID tenantId, UUID orgUnitId, UUID userId) {
		List<UserOrgMembership> existing = userOrgMembershipMapper.findByTenantIdAndUserId(tenantId, userId);
		if (existing.stream().anyMatch(m -> orgUnitId.equals(m.getOrgUnitId()))) {
			return false;
		}
		orgUnitMemberService.addMember(tenantId, orgUnitId, userId);
		return true;
	}

	/**
	 * 预览里手新加的部门：不查钉钉快照，不写导入保护。dingDeptId 只是这次请求里的临时编号。
	 *
	 * @return [新建账号, 关联已有, 跳过, 新加入部门的人数, 是否新建过账号]
	 */
	private int[] importManualUnit(Tenant tenant, DingTalkOrgImportRequest.Unit u, String initialPassword,
			Map<Long, OrgUnit> resolvedByDept, Map<String, DingTalkOrgImportUserResolver.Outcome> resolvedUsers,
			DingTalkOrgImportResultResponse result) {
		OrgUnit parent = u.getParentDingDeptId() != null ? resolvedByDept.get(u.getParentDingDeptId())
				: u.getParentOrgUnitId() == null ? null : orgUnitMapper.findById(u.getParentOrgUnitId());
		OrgUnitCreateRequest create = new OrgUnitCreateRequest();
		create.setCode(uniqueLocalCode(tenant.getId()));
		create.setName(u.getName().trim());
		create.setParentId(parent == null ? null : parent.getId());
		create.setSortOrder(0);
		OrgUnitResponse created = orgUnitService.create(tenant.getId(), create);
		OrgUnit unit = orgUnitMapper.findById(created.getId());
		resolvedByDept.put(u.getDingDeptId(), unit);
		DingTalkOrgImportResultResponse.UnitResult ur = new DingTalkOrgImportResultResponse.UnitResult();
		ur.setAction("CREATED");
		ur.setOrgUnitId(unit.getId());
		ur.setName(unit.getName());
		ur.setPath(unit.getPath());
		ur.setDingName(unit.getName());
		ur.setNote("预览里新加的部门，不对应钉钉部门");
		result.getUnits().add(ur);
		List<String> selected = u.getDingUserids() == null ? List.of()
				: u.getDingUserids().stream().filter(StringUtils::hasText).distinct().toList();
		int usersCreated = 0;
		int usersLinked = 0;
		int usersSkipped = 0;
		int membershipsAdded = 0;
		int anyCreate = 0;
		Map<String, DingTalkMirrorUser> mirrorUsers = selected.isEmpty() ? Map.of()
				: mapper.findMirrorUsers(selected).stream()
						.collect(Collectors.toMap(DingTalkMirrorUser::getDingUserid, Function.identity(), (a, b) -> a));
		for (String userid : selected) {
			DingTalkOrgImportResultResponse.UserResult r = new DingTalkOrgImportResultResponse.UserResult();
			r.setDingUserid(userid);
			r.setOrgUnitId(unit.getId());
			DingTalkMirrorUser ding = mirrorUsers.get(userid);
			if (ding == null || !"ACTIVE".equals(ding.getStatus())) {
				r.setAction(DingTalkOrgImportUserResolver.SKIPPED);
				r.setReason("钉钉快照里没有此人或已离职");
				usersSkipped++;
				result.getUsers().add(r);
				continue;
			}
			r.setName(ding.getName());
			DingTalkOrgImportUserResolver.Outcome outcome = resolvedUsers.get(userid);
			if (outcome == null) {
				outcome = userResolver.resolve(tenant.getId(), tenant.getCode(), ding, initialPassword);
				resolvedUsers.put(userid, outcome);
				if (DingTalkOrgImportUserResolver.CREATED.equals(outcome.action())) {
					usersCreated++;
					anyCreate = 1;
				}
				else if (DingTalkOrgImportUserResolver.LINKED.equals(outcome.action())) {
					usersLinked++;
				}
			}
			r.setAction(outcome.action());
			r.setReason(outcome.reason());
			r.setIamUserId(outcome.userId());
			r.setEmail(outcome.email());
			if (outcome.skipped()) {
				usersSkipped++;
			}
			else {
				boolean added = addMembership(tenant.getId(), unit.getId(), outcome.userId());
				if (added) {
					membershipsAdded++;
					r.setMembershipAdded(true);
				}
			}
			result.getUsers().add(r);
		}
		return new int[] { usersCreated, usersLinked, usersSkipped, membershipsAdded, anyCreate };
	}

	private String uniqueLocalCode(UUID tenantId) {
		String code;
		do {
			code = "local-" + UUID.randomUUID().toString().substring(0, 8);
		}
		while (orgUnitMapper.findByTenantIdAndCode(tenantId, code) != null);
		return code;
	}

	private String uniqueCode(UUID tenantId, Long dingDeptId) {
		String base = CODE_PREFIX + dingDeptId;
		String code = base;
		int i = 2;
		while (orgUnitMapper.findByTenantIdAndCode(tenantId, code) != null) {
			code = base + "-" + i++;
		}
		return code;
	}

	private void rejectWeakPassword(String op, Tenant tenant, String initialPassword) {
		String weak = UserPasswordPolicy.validateIfPresent(initialPassword);
		if (weak != null) {
			throw reject(op, "validate-initial-password", tenant, weak);
		}
	}

	private static String nameOf(DingTalkOrgImportRequest.Unit u, DingTalkMirrorDept dept) {
		return StringUtils.hasText(u.getName()) ? u.getName().trim() : dept.getName();
	}

	private static String mode(DingTalkOrgImportRequest.Unit u) {
		return StringUtils.hasText(u.getMode()) ? u.getMode().trim().toUpperCase() : DingTalkOrgImportRequest.MODE_CREATE;
	}

	private static DingTalkOrgImportMember member(UUID orgUnitId, String userid, UUID userId, boolean included) {
		DingTalkOrgImportMember m = new DingTalkOrgImportMember();
		m.setOrgUnitId(orgUnitId);
		m.setDingUserid(userid);
		m.setUserId(userId);
		m.setIncluded(included);
		return m;
	}

	// =====================================================================
	// 导入记录 / 导入部门
	// =====================================================================

	public PageResponse<DingTalkOrgImportBatch> batches(UUID tenantId, int page, int size) {
		int p = Math.max(page, 1);
		int s = size <= 0 ? 20 : Math.min(size, 100);
		return PageResponse.of(mapper.findBatches(tenantId, (p - 1) * s, s), mapper.countBatches(tenantId), p, s);
	}

	public DingTalkOrgImportBatch batch(UUID id) {
		DingTalkOrgImportBatch b = mapper.findBatch(id);
		if (b == null) {
			throw BusinessException.notFound("导入记录不存在");
		}
		return b;
	}

	public List<DingTalkOrgImportUnit> importedUnits(UUID tenantId) {
		return mapper.findUnits(tenantId);
	}

	// =====================================================================
	// 待确认变更
	// =====================================================================

	public PageResponse<DingTalkOrgImportPendingChange> pendingChanges(UUID tenantId, String status, int page, int size) {
		int p = Math.max(page, 1);
		int s = size <= 0 ? 50 : Math.min(size, 200);
		String st = StringUtils.hasText(status) ? status.trim().toUpperCase() : null;
		if ("ALL".equals(st)) {
			st = null;
		}
		return PageResponse.of(mapper.findPendingChanges(tenantId, st, (p - 1) * s, s),
				mapper.countPendingChanges(tenantId, st), p, s);
	}

	public long countPending(UUID tenantId) {
		return mapper.countPendingChanges(tenantId, DingTalkOrgImportPendingChange.PENDING);
	}

	/** 只对比本地镜像表重新检测（不调钉钉接口）。 */
	public DingTalkOrgImportChangeDetector.DetectResult redetect() {
		if (syncRunning()) {
			throw BusinessException.badRequest("钉钉组织同步正在进行中，请稍后再检测");
		}
		return changeDetector.detectAll(null);
	}

	public DingTalkOrgImportPendingChange applyChange(UUID id, DingTalkOrgChangeActionRequest request) {
		return resolveChange(id, request, true);
	}

	public DingTalkOrgImportPendingChange dismissChange(UUID id, DingTalkOrgChangeActionRequest request) {
		return resolveChange(id, request, false);
	}

	private DingTalkOrgImportPendingChange resolveChange(UUID id, DingTalkOrgChangeActionRequest request, boolean apply) {
		UUID operator = AuthContext.getUserId();
		String op = apply ? "pending-change.apply" : "pending-change.dismiss";
		DingTalkOrgChangeActionRequest req = request == null ? new DingTalkOrgChangeActionRequest() : request;
		DingTalkOrgImportPendingChange change = mapper.findPendingChange(id);
		if (change == null) {
			throw BusinessException.notFound("待确认变更不存在");
		}
		Tenant tenant = tenantService.requireTenant(change.getTenantId());
		if (!DingTalkOrgImportPendingChange.PENDING.equals(change.getStatus())) {
			throw reject(op, "check-status", tenant, "该变更已处理（状态 " + change.getStatus() + "）");
		}
		if (apply && DingTalkOrgImportPendingChange.MEMBER_JOINED.equals(change.getChangeType())) {
			rejectWeakPassword(op, tenant, req.getInitialPassword());
		}
		try {
			tx.executeWithoutResult(status -> {
				acquireLockOrReject(op, tenant);
				// 拿到锁后重新读：等锁期间可能已被检测作废或被别人处理
				DingTalkOrgImportPendingChange fresh = mapper.findPendingChange(id);
				if (fresh == null || !DingTalkOrgImportPendingChange.PENDING.equals(fresh.getStatus())) {
					throw reject(op, "check-status", tenant, "该变更已处理（状态 " + (fresh == null ? "已删除" : fresh.getStatus()) + "）");
				}
				DingTalkOrgImportUnit unit = mapper.findUnit(change.getOrgUnitId());
				String note = apply ? applyInternal(tenant, unit, fresh, req) : dismissInternal(unit, fresh);
				String fullNote = StringUtils.hasText(req.getNote()) ? note + "；备注：" + req.getNote().trim() : note;
				int updated = mapper.resolvePendingChange(id, apply ? DingTalkOrgImportPendingChange.APPLIED
						: DingTalkOrgImportPendingChange.DISMISSED, operator, OffsetDateTime.now(), fullNote);
				if (updated == 0) {
					throw reject(op, "resolve", tenant, "该变更已被其他人处理");
				}
				adminAuditService.record("dingtalk_org_import_pending_changes", id, AdminAuditService.UPDATE,
						AdminAuditService.snapshot("status", DingTalkOrgImportPendingChange.PENDING),
						AdminAuditService.snapshot("status", apply ? "APPLIED" : "DISMISSED", "changeType",
								change.getChangeType(), "orgUnitId", change.getOrgUnitId(), "dingDeptId",
								change.getDingDeptId(), "dingUserid", change.getDingUserid(), "note", fullNote));
			});
		}
		catch (RuntimeException ex) {
			log.error("DingTalk org import pending change failed: operator={} tenant={}({}) op={} changeId={} type={} "
							+ "orgUnitId={} dingDeptId={} dingUserid={} step=resolve-change reason={}",
					operator, tenant.getCode(), tenant.getId(), op, id, change.getChangeType(), change.getOrgUnitId(),
					change.getDingDeptId(), change.getDingUserid(), ex.getMessage(),
					ex instanceof BusinessException ? null : ex);
			throw ex;
		}
		log.info("DingTalk org import pending change resolved: operator={} tenant={}({}) op={} changeId={} type={} "
						+ "orgUnitId={} dingDeptId={} dingUserid={}",
				operator, tenant.getCode(), tenant.getId(), op, id, change.getChangeType(), change.getOrgUnitId(),
				change.getDingDeptId(), change.getDingUserid());
		return mapper.findPendingChange(id);
	}

	private String applyInternal(Tenant tenant, DingTalkOrgImportUnit unit, DingTalkOrgImportPendingChange change,
			DingTalkOrgChangeActionRequest req) {
		String op = "pending-change.apply";
		switch (change.getChangeType()) {
			case DingTalkOrgImportPendingChange.MEMBER_JOINED -> {
				DingTalkMirrorUser ding = mapper.findMirrorUsers(List.of(change.getDingUserid())).stream().findFirst()
						.orElse(null);
				if (ding == null || !"ACTIVE".equals(ding.getStatus())) {
					throw reject(op, "load-mirror-user", tenant, "钉钉快照里已没有此人，无法应用");
				}
				if (!"ACTIVE".equals(unit.getOrgUnitStatus())) {
					throw reject(op, "check-org-unit", tenant, "IAM 部门「" + unit.getOrgUnitName() + "」已停用，不能加入成员");
				}
				DingTalkOrgImportUserResolver.Outcome outcome = userResolver.resolve(tenant.getId(), tenant.getCode(), ding,
						req.getInitialPassword());
				if (outcome.skipped()) {
					throw reject(op, "resolve-user", tenant, outcome.reason());
				}
				boolean added = addMembership(tenant.getId(), unit.getOrgUnitId(), outcome.userId());
				DingTalkOrgImportMember m = member(unit.getOrgUnitId(), ding.getDingUserid(), outcome.userId(), true);
				m.setMembershipAdded(added);
				mapper.upsertMember(m);
				return ("CREATED".equals(outcome.action()) ? "已新建账号 " : "已关联账号 ") + outcome.email()
						+ (added ? "，并加入部门" : "（已是部门成员）");
			}
			case DingTalkOrgImportPendingChange.MEMBER_LEFT -> {
				DingTalkOrgImportMember baseline = mapper.findMembers(unit.getOrgUnitId()).stream()
						.filter(m -> change.getDingUserid().equals(m.getDingUserid())).findFirst().orElse(null);
				String note = "已停止跟踪";
				if (baseline != null && baseline.getUserId() != null) {
					boolean isMember = userOrgMembershipMapper.findByTenantIdAndUserId(tenant.getId(), baseline.getUserId())
							.stream().anyMatch(m -> unit.getOrgUnitId().equals(m.getOrgUnitId()));
					if (isMember && Boolean.TRUE.equals(baseline.getMembershipAdded())) {
						// 只撤销导入新增的成员关系
						orgUnitMemberService.removeMember(tenant.getId(), unit.getOrgUnitId(), baseline.getUserId());
						note = "已从部门移除（账号与角色不变）";
					}
					else if (isMember) {
						note = "已停止跟踪（此人导入前就已是部门成员，成员关系保留）";
					}
				}
				mapper.deleteMember(unit.getOrgUnitId(), change.getDingUserid());
				return note;
			}
			case DingTalkOrgImportPendingChange.DEPT_RENAMED -> {
				String dingName = change.getNewValue() == null ? "" : change.getNewValue().trim();
				if (dingName.isEmpty()) {
					throw reject(op, "apply-rename", tenant, "钉钉新名称为空，不能应用；请点「忽略」后在「组织部门架构」里手工改名");
				}
				String iamName = dingName.length() > MAX_NAME ? dingName.substring(0, MAX_NAME) : dingName;
				OrgUnitUpdateRequest update = new OrgUnitUpdateRequest();
				update.setName(iamName);
				orgUnitService.update(tenant.getId(), unit.getOrgUnitId(), update);
				mapper.updateUnitBaseline(unit.getOrgUnitId(), change.getNewValue(), unit.getDingParentDeptId(),
						unit.getDingStatus());
				return "IAM 部门已改名为「" + iamName + "」"
						+ (iamName.length() < dingName.length() ? "（钉钉名称超过 " + MAX_NAME + " 个字符，已截断）" : "");
			}
			case DingTalkOrgImportPendingChange.DEPT_REMOVED -> {
				if (DingTalkOrgImportUnit.MODE_LINKED.equals(unit.getImportMode())) {
					// 并入的是导入前就有的 IAM 部门：只停止跟踪，不停用部门
					mapper.updateUnitTracking(unit.getOrgUnitId(), false, unit.getDingName(), unit.getDingParentDeptId(),
							DingTalkOrgImportChangeDetector.REMOVED);
					return "已停止跟踪：IAM 部门「" + unit.getOrgUnitName() + "」是导入前就有的部门，保留不停用";
				}
				orgUnitService.softDelete(tenant.getId(), unit.getOrgUnitId());
				mapper.updateUnitBaseline(unit.getOrgUnitId(), unit.getDingName(), unit.getDingParentDeptId(),
						DingTalkOrgImportChangeDetector.REMOVED);
				return "IAM 部门已停用";
			}
			case DingTalkOrgImportPendingChange.DEPT_MOVED -> throw reject(op, "apply-dept-moved", tenant,
					"层级变化不自动应用：请在「组织部门架构」里按需调整上级，然后点「忽略」");
			default -> throw reject(op, "apply", tenant, "未知的变更类型 " + change.getChangeType());
		}
	}

	private String dismissInternal(DingTalkOrgImportUnit unit, DingTalkOrgImportPendingChange change) {
		switch (change.getChangeType()) {
			case DingTalkOrgImportPendingChange.MEMBER_JOINED -> {
				mapper.upsertMember(member(unit.getOrgUnitId(), change.getDingUserid(), null, false));
				return "已忽略：此人记为「未导入」，以后不再提示";
			}
			case DingTalkOrgImportPendingChange.MEMBER_LEFT -> {
				mapper.deleteMember(unit.getOrgUnitId(), change.getDingUserid());
				return "已忽略：IAM 成员关系保留，不再跟踪此人";
			}
			case DingTalkOrgImportPendingChange.DEPT_RENAMED -> {
				mapper.updateUnitBaseline(unit.getOrgUnitId(), change.getNewValue(), unit.getDingParentDeptId(),
						unit.getDingStatus());
				return "已忽略：保留 IAM 名称「" + unit.getOrgUnitName() + "」";
			}
			case DingTalkOrgImportPendingChange.DEPT_MOVED -> {
				Long newParent = "null".equals(change.getNewValue()) || change.getNewValue() == null ? null
						: Long.valueOf(change.getNewValue());
				mapper.updateUnitBaseline(unit.getOrgUnitId(), unit.getDingName(), newParent, unit.getDingStatus());
				return "已忽略：IAM 层级保持不变";
			}
			case DingTalkOrgImportPendingChange.DEPT_REMOVED -> {
				mapper.updateUnitBaseline(unit.getOrgUnitId(), unit.getDingName(), unit.getDingParentDeptId(),
						DingTalkOrgImportChangeDetector.REMOVED);
				return "已忽略：IAM 部门保留";
			}
			default -> throw BusinessException.badRequest("未知的变更类型 " + change.getChangeType());
		}
	}

	// =====================================================================
	// helpers
	// =====================================================================

	private void acquireLockOrReject(String op, Tenant tenant) {
		if (!advisoryLock.tryLockXact(LOCK_DINGTALK_ORG_IMPORT)) {
			throw reject(op, "acquire-lock", tenant, "另一个钉钉导入、变更处理、变更检测或正式组织映射正在进行，请稍后再试");
		}
	}

	private boolean syncRunning() {
		DingTalkOrgSyncRun running = syncRunMapper.findLatestRunning();
		return running != null && running.getStartedAt() != null
				&& running.getStartedAt().isAfter(OffsetDateTime.now().minusHours(2));
	}

	private BusinessException reject(String op, String step, Tenant tenant, String reason) {
		log.warn("DingTalk org import rejected: operator={} tenant={}({}) op={} step={} reason={}",
				AuthContext.getUserId(), tenant == null ? null : tenant.getCode(), tenant == null ? null : tenant.getId(),
				op, step, reason);
		return BusinessException.badRequest(reason);
	}

	private String operatorName(UUID operator) {
		if (operator == null) {
			return null;
		}
		User u = userMapper.findById(operator);
		return u == null ? null : (StringUtils.hasText(u.getDisplayName()) ? u.getDisplayName() : u.getEmail());
	}

	private static String toJson(Object value) {
		try {
			return JSON.writeValueAsString(value);
		}
		catch (JsonProcessingException ex) {
			return "{\"error\":\"serialize detail failed: " + ex.getMessage().replace("\"", "'") + "\"}";
		}
	}

	private static String trim(String message) {
		if (message == null) {
			return "unknown error";
		}
		return message.length() <= 2000 ? message : message.substring(0, 2000);
	}
}
