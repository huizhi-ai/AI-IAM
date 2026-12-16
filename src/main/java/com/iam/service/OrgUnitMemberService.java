package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.OrgUnit;
import com.iam.domain.UserOrgMembership;
import com.iam.domain.UserOrgUnitView;
import com.iam.dto.UserOrgUnitResponse;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import com.iam.security.AuthContext;
import com.iam.security.PlatformAdminAuthorization;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** 部门成员：加入/移出部门、按部门筛用户的条件、批量取用户所属部门。审计按关联表惯例以 userId 作 target id，部门写在快照里。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrgUnitMemberService {

	static final String TABLE = "user_org_memberships";

	private final OrgUnitMapper orgUnitMapper;
	private final UserOrgMembershipMapper userOrgMembershipMapper;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final UserMapper userMapper;
	private final PlatformAdminAuthorization authorization;
	private final AdminAuditService adminAuditService;

	/** 用户列表的部门筛选条件；orgUnitId 为空表示不筛，descendantPathPattern 为空表示不含下级。 */
	public record UserOrgFilter(UUID orgUnitId, String descendantPathPattern) {

		public static final UserOrgFilter NONE = new UserOrgFilter(null, null);
	}

	public UserOrgFilter resolveFilter(UUID tenantId, UUID orgUnitId, boolean includeSubOrgUnits) {
		if (orgUnitId == null) {
			return UserOrgFilter.NONE;
		}
		if (tenantId == null) {
			throw rejected("user.list", "org-filter", null, orgUnitId, null, "orgUnitId given without tenantId",
					BusinessException.badRequest("tenantId is required when filtering by orgUnitId"));
		}
		OrgUnit orgUnit = requireOrgInTenant(tenantId, orgUnitId, "user.list");
		return new UserOrgFilter(orgUnit.getId(),
				includeSubOrgUnits ? OrgUnitMapper.descendantPathPattern(orgUnit.getPath()) : null);
	}

	/** 一次查询取一页用户的所属部门；tenantId 为空时返回所有租户的部门。主部门在前，其余按路径。 */
	public Map<UUID, List<UserOrgUnitResponse>> orgUnitsByUser(UUID tenantId, Collection<UUID> userIds) {
		if (userIds == null || userIds.isEmpty()) {
			return Map.of();
		}
		return userOrgMembershipMapper.findOrgUnitViewsByUserIds(tenantId, List.copyOf(userIds)).stream()
				.collect(Collectors.groupingBy(UserOrgUnitView::getUserId, LinkedHashMap::new,
						Collectors.mapping(OrgUnitMemberService::toResponse, Collectors.toList())));
	}

	@Transactional
	public void addMember(UUID tenantId, UUID orgUnitId, UUID userId) {
		authorization.requireTenantAccess(tenantId);
		OrgUnit orgUnit = requireOrgInTenant(tenantId, orgUnitId, "org.member.add");
		if (!"ACTIVE".equals(orgUnit.getStatus())) {
			throw rejected("org.member.add", "check-org", tenantId, orgUnitId, userId, "org unit is disabled",
					BusinessException.badRequest("Cannot add members to a disabled org unit"));
		}
		if (userMapper.findById(userId) == null) {
			throw rejected("org.member.add", "check-user", tenantId, orgUnitId, userId, "user not found",
					BusinessException.notFound("User not found"));
		}
		if (tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId) == null) {
			throw rejected("org.member.add", "check-tenant-membership", tenantId, orgUnitId, userId,
					"user has no membership in this tenant",
					BusinessException.badRequest("User is not a member of this tenant"));
		}
		if (isMember(tenantId, orgUnitId, userId)) {
			return;
		}
		UserOrgMembership membership = new UserOrgMembership();
		membership.setTenantId(tenantId);
		membership.setUserId(userId);
		membership.setOrgUnitId(orgUnitId);
		membership.setIsPrimary(false);
		userOrgMembershipMapper.insert(membership);
		adminAuditService.record(TABLE, userId, AdminAuditService.CREATE, null,
				snapshot(tenantId, orgUnit, userId));
		log.info("org member added: op=org.member.add operator={} tenantId={} orgUnitId={} orgPath={} userId={}",
				AuthContext.getUserId(), tenantId, orgUnitId, orgUnit.getPath(), userId);
	}

	@Transactional
	public void removeMember(UUID tenantId, UUID orgUnitId, UUID userId) {
		authorization.requireTenantAccess(tenantId);
		OrgUnit orgUnit = requireOrgInTenant(tenantId, orgUnitId, "org.member.remove");
		if (!isMember(tenantId, orgUnitId, userId)) {
			throw rejected("org.member.remove", "check-membership", tenantId, orgUnitId, userId,
					"user is not a member of this org unit",
					BusinessException.notFound("User is not a member of this org unit"));
		}
		userOrgMembershipMapper.delete(tenantId, userId, orgUnitId);
		adminAuditService.record(TABLE, userId, AdminAuditService.DELETE,
				snapshot(tenantId, orgUnit, userId), null);
		log.info("org member removed: op=org.member.remove operator={} tenantId={} orgUnitId={} orgPath={} userId={}",
				AuthContext.getUserId(), tenantId, orgUnitId, orgUnit.getPath(), userId);
	}

	private boolean isMember(UUID tenantId, UUID orgUnitId, UUID userId) {
		return userOrgMembershipMapper.findByTenantIdAndUserId(tenantId, userId).stream()
				.anyMatch(m -> orgUnitId.equals(m.getOrgUnitId()));
	}

	private OrgUnit requireOrgInTenant(UUID tenantId, UUID orgUnitId, String op) {
		OrgUnit orgUnit = orgUnitMapper.findById(orgUnitId);
		if (orgUnit == null || !tenantId.equals(orgUnit.getTenantId())) {
			throw rejected(op, "load-org", tenantId, orgUnitId, null, "org unit not found in tenant",
					BusinessException.notFound("Org unit not found"));
		}
		return orgUnit;
	}

	private BusinessException rejected(String op, String step, UUID tenantId, UUID orgUnitId, UUID userId,
			String reason, BusinessException ex) {
		log.warn("org member request rejected: op={} step={} operator={} tenantId={} orgUnitId={} userId={} reason={}",
				op, step, AuthContext.getUserId(), tenantId, orgUnitId, userId, reason);
		return ex;
	}

	private static Map<String, Object> snapshot(UUID tenantId, OrgUnit orgUnit, UUID userId) {
		return AdminAuditService.snapshot(
				"tenantId", tenantId,
				"orgUnitId", orgUnit.getId(),
				"orgUnitCode", orgUnit.getCode(),
				"orgUnitPath", orgUnit.getPath(),
				"userId", userId);
	}

	private static UserOrgUnitResponse toResponse(UserOrgUnitView view) {
		UserOrgUnitResponse response = new UserOrgUnitResponse();
		response.setTenantId(view.getTenantId());
		response.setOrgUnitId(view.getOrgUnitId());
		response.setCode(view.getCode());
		response.setName(view.getName());
		response.setPath(view.getPath());
		response.setStatus(view.getStatus());
		response.setPrimary(Boolean.TRUE.equals(view.getIsPrimary()));
		return response;
	}
}
