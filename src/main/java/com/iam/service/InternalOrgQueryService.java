package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.App;
import com.iam.domain.OrgUnit;
import com.iam.dto.InternalOrgUnitResponse;
import com.iam.dto.InternalOrgUserItem;
import com.iam.dto.PageResponse;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 内部接口：启用中的部门树，以及按活跃子树查询在职成员 IAM userId。
 * 不走门户 JWT / 管理员鉴权，由调用方持有内部密钥。
 */
@Service
@RequiredArgsConstructor
public class InternalOrgQueryService {

	private static final String ACTIVE = "ACTIVE";
	private static final int DEFAULT_PAGE_SIZE = 200;
	private static final int MAX_PAGE_SIZE = 200;

	private final TenantService tenantService;
	private final AppAdminService appAdminService;
	private final OrgUnitMapper orgUnitMapper;
	private final UserMapper userMapper;
	private final UserOrgMembershipMapper userOrgMembershipMapper;

	public List<InternalOrgUnitResponse> listActiveTree(UUID tenantId) {
		return listActiveTree(tenantId, false, null);
	}

	public List<InternalOrgUnitResponse> listActiveTree(UUID tenantId, boolean nonEmptyOnly, String appCode) {
		tenantService.requireActiveTenant(tenantId);
		String normalizedAppCode = StringUtils.hasText(appCode) ? appCode.trim() : null;
		List<OrgUnit> all = orgUnitMapper.findByTenantId(tenantId);
		Set<UUID> visible = fullyActiveIds(all);
		List<InternalOrgUnitResponse> flat = all.stream()
				.filter(orgUnit -> visible.contains(orgUnit.getId()))
				.map(InternalOrgQueryService::toResponse)
				.collect(Collectors.toList());
		List<InternalOrgUnitResponse> tree = buildTree(flat);
		if (!nonEmptyOnly) {
			return tree;
		}
		UUID appId = null;
		if (normalizedAppCode != null) {
			// 与 getInternal / AppAccessQueryService 一致：租户须已开通且启用该应用，否则 400。
			App app = appAdminService.requireEnabledAppByCode(tenantId, normalizedAppCode);
			appId = app.getId();
		}
		Set<UUID> nonEmptyDirect = new HashSet<>(
				userOrgMembershipMapper.findOrgUnitIdsWithActiveDirectMembers(tenantId, appId));
		return pruneEmptyBranches(tree, nonEmptyDirect);
	}

	public PageResponse<InternalOrgUserItem> listActiveOrgUsers(UUID tenantId, UUID orgUnitId,
			boolean includeSubOrgUnits, int page, int size) {
		if (tenantId == null) {
			throw BusinessException.badRequest("tenantId is required");
		}
		if (orgUnitId == null) {
			throw BusinessException.badRequest("orgUnitId is required");
		}
		tenantService.requireActiveTenant(tenantId);
		List<UUID> orgUnitIds = resolveActiveOrgScope(tenantId, orgUnitId, includeSubOrgUnits);
		int safePage = Math.max(page, 1);
		int safeSize = size <= 0 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
		if (orgUnitIds.isEmpty()) {
			return PageResponse.of(List.of(), 0, safePage, safeSize);
		}
		int offset = (safePage - 1) * safeSize;
		List<InternalOrgUserItem> items = userMapper.searchActiveUsersByOrgUnits(tenantId, orgUnitIds, offset, safeSize);
		long total = userMapper.countActiveIdsByOrgUnits(tenantId, orgUnitIds);
		return PageResponse.of(items, total, safePage, safeSize);
	}

	/**
	 * 目标部门必须存在于该租户、自身为 ACTIVE，且祖先链上没有 DISABLED（否则 404）。
	 * 含下级时只纳入沿途均为 ACTIVE 的子树，不包括「父停用、子仍 ACTIVE」的节点。
	 */
	List<UUID> resolveActiveOrgScope(UUID tenantId, UUID orgUnitId, boolean includeSubOrgUnits) {
		List<OrgUnit> all = orgUnitMapper.findByTenantId(tenantId);
		Set<UUID> visible = fullyActiveIds(all);
		if (!visible.contains(orgUnitId)) {
			throw BusinessException.notFound("Org unit not found");
		}
		if (!includeSubOrgUnits) {
			return List.of(orgUnitId);
		}
		Map<UUID, OrgUnit> byId = all.stream()
				.collect(Collectors.toMap(OrgUnit::getId, orgUnit -> orgUnit, (a, b) -> a, LinkedHashMap::new));
		OrgUnit selected = byId.get(orgUnitId);
		List<UUID> ids = new ArrayList<>();
		ids.add(orgUnitId);
		String parentPath = selected.getPath();
		for (OrgUnit candidate : all) {
			if (orgUnitId.equals(candidate.getId()) || !visible.contains(candidate.getId())) {
				continue;
			}
			if (isStrictDescendantPath(candidate.getPath(), parentPath)) {
				ids.add(candidate.getId());
			}
		}
		return ids;
	}

	/**
	 * 自身及所有祖先均为 ACTIVE 的部门 id。停用节点及其整棵子树都被排除，
	 * 避免组树时把停用父节点下仍为 ACTIVE 的孩子抬成根。
	 */
	static Set<UUID> fullyActiveIds(List<OrgUnit> all) {
		Map<UUID, OrgUnit> byId = new HashMap<>();
		for (OrgUnit orgUnit : all) {
			if (orgUnit.getId() != null) {
				byId.put(orgUnit.getId(), orgUnit);
			}
		}
		Map<UUID, Boolean> memo = new HashMap<>();
		Set<UUID> visible = new LinkedHashSet<>();
		for (OrgUnit orgUnit : all) {
			if (orgUnit.getId() != null && isFullyActive(orgUnit.getId(), byId, memo, new HashSet<>())) {
				visible.add(orgUnit.getId());
			}
		}
		return visible;
	}

	/**
	 * 自底向上：节点保留当且仅当自己有符合条件的直属成员，或至少有一个保留下来的子节点。
	 */
	static List<InternalOrgUnitResponse> pruneEmptyBranches(List<InternalOrgUnitResponse> roots,
			Set<UUID> nonEmptyDirect) {
		List<InternalOrgUnitResponse> kept = new ArrayList<>();
		for (InternalOrgUnitResponse root : roots) {
			if (keepAfterPrune(root, nonEmptyDirect)) {
				kept.add(root);
			}
		}
		return kept;
	}

	private static boolean keepAfterPrune(InternalOrgUnitResponse node, Set<UUID> nonEmptyDirect) {
		List<InternalOrgUnitResponse> keptChildren = new ArrayList<>();
		for (InternalOrgUnitResponse child : node.getChildren()) {
			if (keepAfterPrune(child, nonEmptyDirect)) {
				keptChildren.add(child);
			}
		}
		node.setChildren(keptChildren);
		return nonEmptyDirect.contains(node.getId()) || !keptChildren.isEmpty();
	}

	private static boolean isFullyActive(UUID id, Map<UUID, OrgUnit> byId, Map<UUID, Boolean> memo,
			Set<UUID> visiting) {
		Boolean cached = memo.get(id);
		if (cached != null) {
			return cached;
		}
		if (!visiting.add(id)) {
			memo.put(id, false);
			return false;
		}
		OrgUnit orgUnit = byId.get(id);
		boolean active;
		if (orgUnit == null || !ACTIVE.equals(orgUnit.getStatus())) {
			active = false;
		}
		else if (orgUnit.getParentId() == null) {
			active = true;
		}
		else {
			active = isFullyActive(orgUnit.getParentId(), byId, memo, visiting);
		}
		visiting.remove(id);
		memo.put(id, active);
		return active;
	}

	private static boolean isStrictDescendantPath(String path, String ancestorPath) {
		if (!StringUtils.hasText(path) || !StringUtils.hasText(ancestorPath)) {
			return false;
		}
		return path.startsWith(ancestorPath + "/");
	}

	private static List<InternalOrgUnitResponse> buildTree(List<InternalOrgUnitResponse> flat) {
		Map<UUID, InternalOrgUnitResponse> map = new LinkedHashMap<>();
		for (InternalOrgUnitResponse node : flat) {
			map.put(node.getId(), node);
		}
		List<InternalOrgUnitResponse> roots = new ArrayList<>();
		for (InternalOrgUnitResponse node : flat) {
			if (node.getParentId() == null || !map.containsKey(node.getParentId())) {
				roots.add(node);
			}
			else {
				map.get(node.getParentId()).getChildren().add(node);
			}
		}
		return roots;
	}

	private static InternalOrgUnitResponse toResponse(OrgUnit orgUnit) {
		InternalOrgUnitResponse response = new InternalOrgUnitResponse();
		response.setId(orgUnit.getId());
		response.setParentId(orgUnit.getParentId());
		response.setCode(orgUnit.getCode());
		response.setName(orgUnit.getName());
		response.setSortOrder(orgUnit.getSortOrder());
		response.setStatus(orgUnit.getStatus());
		return response;
	}
}
