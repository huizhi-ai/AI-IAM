package com.iam.mapper;

import com.iam.domain.UserRole;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface UserRoleMapper {

	List<UserRole> findByUserId(@Param("userId") UUID userId);

	UserRole findByTenantIdAndUserIdAndRoleId(@Param("tenantId") UUID tenantId,
			@Param("userId") UUID userId, @Param("roleId") UUID roleId);

	/** 一批用户在本租户的角色绑定：本应用角色 + 租户级角色（app_id 为空），带 granted_at。 */
	List<com.iam.domain.UserRoleGrantView> findGrantsByTenantIdAndUserIdsForApp(@Param("tenantId") UUID tenantId,
			@Param("userIds") List<UUID> userIds, @Param("appId") UUID appId);

	int insert(UserRole userRole);

	/**
	 * 统计「有效平台超管」人数（排除 excludeUserId）：platform 租户 ACTIVE、用户 ACTIVE、platform 租户成员 ACTIVE，
	 * 且持有 platform 租户上 app_id 为空的 platform.admin。用于禁止移除 / 停用最后一个平台超管。
	 */
	long countActivePlatformAdminsExcluding(@Param("platformTenantCode") String platformTenantCode,
			@Param("roleCode") String roleCode,
			@Param("excludeUserId") UUID excludeUserId);

	int delete(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId,
			@Param("roleId") UUID roleId);
}
