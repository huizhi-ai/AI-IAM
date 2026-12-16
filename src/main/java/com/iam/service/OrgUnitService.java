package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.OrgUnit;
import com.iam.domain.OrgUnitMemberCount;
import com.iam.dto.OrgUnitCreateRequest;
import com.iam.dto.OrgUnitResponse;
import com.iam.dto.OrgUnitUpdateRequest;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import com.iam.security.AuthContext;
import com.iam.security.PlatformAdminAuthorization;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrgUnitService {

	private static final String ACTIVE = "ACTIVE";
	private static final String DISABLED = "DISABLED";

	private final OrgUnitMapper orgUnitMapper;
	private final TenantService tenantService;
	private final PlatformAdminAuthorization authorization;
	private final AdminAuditService adminAuditService;
	private final UserOrgMembershipMapper userOrgMembershipMapper;
	private final OrgUnitMemberService orgUnitMemberService;

	/** 部门树，每个节点带 memberCount（直属）和 totalMemberCount（含下级，按用户去重）。 */
	public List<OrgUnitResponse> listTree(UUID tenantId) {
		authorization.requireTenantAccess(tenantId);
		tenantService.requireTenant(tenantId);
		Map<UUID, OrgUnitMemberCount> counts = userOrgMembershipMapper.countMembersByTenant(tenantId).stream()
				.collect(Collectors.toMap(OrgUnitMemberCount::getOrgUnitId, Function.identity(), (a, b) -> a));
		List<OrgUnitResponse> flat = orgUnitMapper.findByTenantId(tenantId).stream()
				.map(orgUnit -> withCounts(toResponse(orgUnit), counts.get(orgUnit.getId())))
				.collect(Collectors.toList());
		return buildTree(flat);
	}

	@Transactional
	public OrgUnitResponse create(UUID tenantId, OrgUnitCreateRequest request) {
		authorization.requireTenantAccess(tenantId);
		tenantService.requireTenant(tenantId);
		if (orgUnitMapper.findByTenantIdAndCode(tenantId, request.getCode().trim()) != null) {
			throw BusinessException.badRequest("Org unit code already exists");
		}
		OrgUnit parent = null;
		if (request.getParentId() != null) {
			parent = requireOrgInTenant(request.getParentId(), tenantId);
			if (!isActive(parent)) {
				throw rejected("org.create", "check-parent", tenantId, null, request.getCode(),
						"parentId=" + parent.getId() + " parentCode=" + parent.getCode(), "parent org unit is disabled",
						BusinessException.badRequest("Cannot create an org unit under a disabled parent"));
			}
		}
		OrgUnit orgUnit = new OrgUnit();
		orgUnit.setId(UUID.randomUUID());
		orgUnit.setTenantId(tenantId);
		orgUnit.setParentId(request.getParentId());
		orgUnit.setCode(request.getCode().trim());
		orgUnit.setName(request.getName().trim());
		orgUnit.setSortOrder(request.getSortOrder() == null ? 0 : request.getSortOrder());
		orgUnit.setLeaderUserId(request.getLeaderUserId());
		orgUnit.setStatus(ACTIVE);
		applyPathAndDepth(orgUnit, parent);
		orgUnitMapper.insert(orgUnit);
		OrgUnit created = orgUnitMapper.findById(orgUnit.getId());
		adminAuditService.record("org_units", created.getId(), AdminAuditService.CREATE, null, orgSnapshot(created));
		ensureLeaderMembership(tenantId, created.getId(), request.getLeaderUserId());
		return toResponse(created);
	}

	/**
	 * 改编码或上级会改变本部门的物化路径；同一事务内把整棵子树的 path/depth 一起平移，
	 * 否则按 path 前缀算的数据范围（部门及下级）会漏掉下级部门。
	 * parentId 为空表示「不改上级」；移回顶级用 moveToRoot=true，清空负责人用 clearLeader=true。
	 */
	@Transactional
	public OrgUnitResponse update(UUID tenantId, UUID id, OrgUnitUpdateRequest request) {
		authorization.requireTenantAccess(tenantId);
		OrgUnit orgUnit = requireOrgInTenant(id, tenantId);
		rejectConflictingFlags(orgUnit, request);
		Map<String, Object> before = orgSnapshot(orgUnit);
		String oldPath = orgUnit.getPath();
		int oldDepth = depthOf(orgUnit);
		if (StringUtils.hasText(request.getCode()) && !request.getCode().equals(orgUnit.getCode())) {
			OrgUnit byCode = orgUnitMapper.findByTenantIdAndCode(tenantId, request.getCode().trim());
			if (byCode != null && !byCode.getId().equals(id)) {
				throw BusinessException.badRequest("Org unit code already exists");
			}
			orgUnit.setCode(request.getCode().trim());
		}
		if (StringUtils.hasText(request.getName())) {
			orgUnit.setName(request.getName().trim());
		}
		if (request.getSortOrder() != null) {
			orgUnit.setSortOrder(request.getSortOrder());
		}
		applyLeader(orgUnit, request);
		applyPlacement(orgUnit, request);
		orgUnitMapper.update(orgUnit);
		cascadeDescendantPaths(orgUnit, oldPath, oldDepth);
		OrgUnit updated = orgUnitMapper.findById(id);
		adminAuditService.record("org_units", id, AdminAuditService.UPDATE, before, orgSnapshot(updated));
		if (!Boolean.TRUE.equals(request.getClearLeader())) {
			ensureLeaderMembership(tenantId, id, request.getLeaderUserId());
		}
		return toResponse(updated);
	}

	@Transactional
	public OrgUnitResponse softDelete(UUID tenantId, UUID id) {
		authorization.requireTenantAccess(tenantId);
		OrgUnit orgUnit = requireOrgInTenant(id, tenantId);
		Map<String, Object> before = orgSnapshot(orgUnit);
		orgUnitMapper.updateStatus(id, DISABLED);
		OrgUnit updated = orgUnitMapper.findById(id);
		adminAuditService.record("org_units", id, AdminAuditService.UPDATE, before, orgSnapshot(updated));
		return toResponse(updated);
	}

	/** 重新启用已停用的部门；上级仍停用时拒绝（先启用上级）。已启用则原样返回。不级联启用下级。 */
	@Transactional
	public OrgUnitResponse enable(UUID tenantId, UUID id) {
		authorization.requireTenantAccess(tenantId);
		OrgUnit orgUnit = requireOrgInTenant(id, tenantId);
		if (isActive(orgUnit)) {
			return toResponse(orgUnit);
		}
		if (orgUnit.getParentId() != null) {
			OrgUnit parent = requireOrgInTenant(orgUnit.getParentId(), tenantId);
			if (!isActive(parent)) {
				throw rejected("org.enable", "check-parent", tenantId, orgUnit.getId(), orgUnit.getCode(),
						"parentId=" + parent.getId() + " parentCode=" + parent.getCode(), "parent org unit is disabled",
						BusinessException.badRequest("Cannot enable an org unit while its parent is disabled; enable the parent first"));
			}
		}
		Map<String, Object> before = orgSnapshot(orgUnit);
		orgUnitMapper.updateStatus(id, ACTIVE);
		OrgUnit updated = orgUnitMapper.findById(id);
		adminAuditService.record("org_units", id, AdminAuditService.UPDATE, before, orgSnapshot(updated));
		log.info("org unit enabled: op=org.enable operator={} tenantId={} orgUnitId={} code={} path={}",
				AuthContext.getUserId(), tenantId, id, orgUnit.getCode(), orgUnit.getPath());
		return toResponse(updated);
	}

	/** 互斥的字段组合在动任何东西之前就拒绝。 */
	private void rejectConflictingFlags(OrgUnit orgUnit, OrgUnitUpdateRequest request) {
		if (Boolean.TRUE.equals(request.getClearLeader()) && request.getLeaderUserId() != null) {
			throw rejected("org.update", "validate-request", orgUnit.getTenantId(), orgUnit.getId(), orgUnit.getCode(),
					"leaderUserId=" + request.getLeaderUserId(), "clearLeader and leaderUserId both given",
					BusinessException.badRequest("clearLeader and leaderUserId cannot be used together"));
		}
		if (Boolean.TRUE.equals(request.getMoveToRoot()) && request.getParentId() != null) {
			throw rejected("org.update", "validate-request", orgUnit.getTenantId(), orgUnit.getId(), orgUnit.getCode(),
					"parentId=" + request.getParentId(), "moveToRoot and parentId both given",
					BusinessException.badRequest("moveToRoot and parentId cannot be used together"));
		}
	}

	private void applyLeader(OrgUnit orgUnit, OrgUnitUpdateRequest request) {
		if (Boolean.TRUE.equals(request.getClearLeader())) {
			orgUnit.setLeaderUserId(null);
		}
		else if (request.getLeaderUserId() != null) {
			orgUnit.setLeaderUserId(request.getLeaderUserId());
		}
	}

	/**
	 * 设置或更换负责人时，把该用户加入本部门成员（已在成员列表则跳过，幂等）。
	 * 清空或更换负责人时不会自动把原负责人移出成员列表。
	 * 钉钉正式映射走 {@code OrgUnitMapper.updateLeaderUserId}，不经过本方法，同步行为保持不变。
	 */
	private void ensureLeaderMembership(UUID tenantId, UUID orgUnitId, UUID leaderUserId) {
		if (leaderUserId == null) {
			return;
		}
		orgUnitMemberService.addMember(tenantId, orgUnitId, leaderUserId);
	}

	/** 决定新位置：移回顶级 / 换上级 / 只改编码时按原上级重算路径。 */
	private void applyPlacement(OrgUnit orgUnit, OrgUnitUpdateRequest request) {
		if (Boolean.TRUE.equals(request.getMoveToRoot())) {
			orgUnit.setParentId(null);
			applyPathAndDepth(orgUnit, null);
		}
		else if (request.getParentId() != null) {
			OrgUnit parent = requireMovableParent(orgUnit, request.getParentId());
			orgUnit.setParentId(parent.getId());
			applyPathAndDepth(orgUnit, parent);
		}
		else if (StringUtils.hasText(request.getCode())) {
			OrgUnit parent = orgUnit.getParentId() == null ? null
					: requireOrgInTenant(orgUnit.getParentId(), orgUnit.getTenantId());
			applyPathAndDepth(orgUnit, parent);
		}
	}

	/**
	 * 新上级必须在同租户、处于启用状态，且不能是自己或自己的下级（否则树成环）。
	 * 成环按 parent_id 向上走判断，不依赖可能过期的 path。
	 */
	private OrgUnit requireMovableParent(OrgUnit orgUnit, UUID parentId) {
		if (parentId.equals(orgUnit.getId())) {
			throw rejectMove(orgUnit, parentId, "target parent is the org unit itself",
					BusinessException.badRequest("An org unit cannot be its own parent"));
		}
		OrgUnit parent = requireOrgInTenant(parentId, orgUnit.getTenantId());
		if (!isActive(parent)) {
			throw rejectMove(orgUnit, parentId, "target parent is disabled",
					BusinessException.badRequest("Cannot move an org unit under a disabled parent"));
		}
		Set<UUID> visited = new HashSet<>();
		for (OrgUnit cursor = parent; cursor != null && visited.add(cursor.getId());
				cursor = cursor.getParentId() == null ? null : orgUnitMapper.findById(cursor.getParentId())) {
			if (orgUnit.getId().equals(cursor.getId())) {
				throw rejectMove(orgUnit, parentId, "target parent is a descendant of the org unit (would create a cycle)",
						BusinessException.badRequest("An org unit cannot be moved under its own descendant"));
			}
		}
		return parent;
	}

	private BusinessException rejectMove(OrgUnit orgUnit, UUID parentId, String reason, BusinessException ex) {
		return rejected("org.update", "change-parent", orgUnit.getTenantId(), orgUnit.getId(), orgUnit.getCode(),
				"path=" + orgUnit.getPath() + " targetParentId=" + parentId, reason, ex);
	}

	/** 统一的拒绝日志：谁、哪个租户、什么操作/步骤、为什么。返回异常供 throw。 */
	private BusinessException rejected(String op, String step, UUID tenantId, UUID orgUnitId, String code,
			String detail, String reason, BusinessException ex) {
		log.warn("org unit request rejected: op={} step={} operator={} tenantId={} orgUnitId={} code={} {} reason={}",
				op, step, AuthContext.getUserId(), tenantId, orgUnitId, code, detail, reason);
		return ex;
	}

	/** 路径没变就什么都不做；变了就一条 UPDATE 平移所有下级，并给每个被平移的下级记一条审计。 */
	private void cascadeDescendantPaths(OrgUnit orgUnit, String oldPath, int oldDepth) {
		String newPath = orgUnit.getPath();
		int depthDelta = depthOf(orgUnit) - oldDepth;
		if (!StringUtils.hasText(oldPath) || (oldPath.equals(newPath) && depthDelta == 0)) {
			return;
		}
		UUID tenantId = orgUnit.getTenantId();
		List<OrgUnit> descendants = orgUnitMapper.findDescendants(tenantId, oldPath);
		if (descendants.isEmpty()) {
			return;
		}
		int rebased = orgUnitMapper.rebaseDescendants(tenantId, oldPath, newPath, depthDelta);
		if (rebased != descendants.size()) {
			log.warn("org unit descendant count changed during rebase: op=org.update step=rebase-descendants operator={} tenantId={} orgUnitId={} oldPath={} newPath={} expected={} rebased={} reason=concurrent org change",
					AuthContext.getUserId(), tenantId, orgUnit.getId(), oldPath, newPath, descendants.size(), rebased);
		}
		Map<UUID, OrgUnit> afterById = orgUnitMapper.findDescendants(tenantId, newPath).stream()
				.collect(Collectors.toMap(OrgUnit::getId, Function.identity(), (a, b) -> a));
		for (OrgUnit beforeRow : descendants) {
			OrgUnit afterRow = afterById.get(beforeRow.getId());
			if (afterRow != null) {
				adminAuditService.record("org_units", beforeRow.getId(), AdminAuditService.UPDATE,
						orgSnapshot(beforeRow), orgSnapshot(afterRow));
			}
		}
		log.info("org unit descendants rebased: op=org.update operator={} tenantId={} orgUnitId={} oldPath={} newPath={} depthDelta={} descendants={}",
				AuthContext.getUserId(), tenantId, orgUnit.getId(), oldPath, newPath, depthDelta, rebased);
	}

	private void applyPathAndDepth(OrgUnit orgUnit, OrgUnit parent) {
		if (parent == null) {
			orgUnit.setDepth(0);
			orgUnit.setPath("/" + orgUnit.getCode());
		}
		else {
			orgUnit.setDepth(depthOf(parent) + 1);
			orgUnit.setPath(parent.getPath() + "/" + orgUnit.getCode());
		}
	}

	private static boolean isActive(OrgUnit orgUnit) {
		return ACTIVE.equals(orgUnit.getStatus());
	}

	private static int depthOf(OrgUnit orgUnit) {
		return Objects.requireNonNullElse(orgUnit.getDepth(), 0);
	}

	private OrgUnit requireOrgInTenant(UUID id, UUID tenantId) {
		OrgUnit orgUnit = orgUnitMapper.findById(id);
		if (orgUnit == null || !tenantId.equals(orgUnit.getTenantId())) {
			throw BusinessException.notFound("Org unit not found");
		}
		return orgUnit;
	}

	private List<OrgUnitResponse> buildTree(List<OrgUnitResponse> flat) {
		Map<UUID, OrgUnitResponse> map = new LinkedHashMap<>();
		for (OrgUnitResponse node : flat) {
			map.put(node.getId(), node);
		}
		List<OrgUnitResponse> roots = new ArrayList<>();
		for (OrgUnitResponse node : flat) {
			if (node.getParentId() == null || !map.containsKey(node.getParentId())) {
				roots.add(node);
			}
			else {
				map.get(node.getParentId()).getChildren().add(node);
			}
		}
		return roots;
	}

	private Map<String, Object> orgSnapshot(OrgUnit orgUnit) {
		return AdminAuditService.snapshot(
				"id", orgUnit.getId(),
				"tenantId", orgUnit.getTenantId(),
				"parentId", orgUnit.getParentId(),
				"code", orgUnit.getCode(),
				"name", orgUnit.getName(),
				"path", orgUnit.getPath(),
				"depth", orgUnit.getDepth(),
				"leaderUserId", orgUnit.getLeaderUserId(),
				"status", orgUnit.getStatus());
	}

	private static OrgUnitResponse withCounts(OrgUnitResponse response, OrgUnitMemberCount count) {
		response.setMemberCount(count == null ? 0L : count.getDirectCount());
		response.setTotalMemberCount(count == null ? 0L : count.getTotalCount());
		return response;
	}

	private OrgUnitResponse toResponse(OrgUnit orgUnit) {
		OrgUnitResponse response = new OrgUnitResponse();
		response.setId(orgUnit.getId());
		response.setTenantId(orgUnit.getTenantId());
		response.setParentId(orgUnit.getParentId());
		response.setCode(orgUnit.getCode());
		response.setName(orgUnit.getName());
		response.setPath(orgUnit.getPath());
		response.setDepth(orgUnit.getDepth());
		response.setSortOrder(orgUnit.getSortOrder());
		response.setLeaderUserId(orgUnit.getLeaderUserId());
		response.setDingDeptId(orgUnit.getDingDeptId());
		response.setStatus(orgUnit.getStatus());
		response.setCreatedAt(orgUnit.getCreatedAt());
		response.setUpdatedAt(orgUnit.getUpdatedAt());
		return response;
	}
}
