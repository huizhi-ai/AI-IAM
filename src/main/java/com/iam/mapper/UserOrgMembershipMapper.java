package com.iam.mapper;

import com.iam.domain.OrgUnitMemberCount;
import com.iam.domain.UserOrgMembership;
import com.iam.domain.UserOrgUnitView;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface UserOrgMembershipMapper {

	List<UserOrgMembership> findByTenantIdAndUserId(@Param("tenantId") UUID tenantId,
			@Param("userId") UUID userId);

	List<UserOrgMembership> findByOrgUnitId(@Param("orgUnitId") UUID orgUnitId);

	/** 一批用户的所属部门（JOIN org_units）；tenantId 为空时不限租户。 */
	List<UserOrgUnitView> findOrgUnitViewsByUserIds(@Param("tenantId") UUID tenantId,
			@Param("userIds") List<UUID> userIds);

	/** 租户内每个部门的直属/含下级成员数（只算 ACTIVE 用户，含下级按用户去重）。 */
	List<OrgUnitMemberCount> countMembersByTenant(@Param("tenantId") UUID tenantId);

	/**
	 * 至少有一名在职直属成员的部门 id（users 与 tenant_memberships 均为 ACTIVE）。
	 * {@code appId} 非空时还要求该用户在该租户下已开通该应用（存在 user_app_assignments 行）。
	 */
	List<UUID> findOrgUnitIdsWithActiveDirectMembers(@Param("tenantId") UUID tenantId,
			@Param("appId") UUID appId);

	int insert(UserOrgMembership membership);

	/** 已存在（含并发写入）时什么也不做；返回 1 = 新插入，0 = 已存在。 */
	int insertIfAbsent(UserOrgMembership membership);

	int delete(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId,
			@Param("orgUnitId") UUID orgUnitId);
}
