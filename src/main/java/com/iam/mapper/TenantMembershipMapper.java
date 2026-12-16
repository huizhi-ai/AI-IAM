package com.iam.mapper;

import com.iam.domain.TenantMembership;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface TenantMembershipMapper {

	List<TenantMembership> findByUserId(@Param("userId") UUID userId);

	TenantMembership findByTenantIdAndUserId(@Param("tenantId") UUID tenantId,
			@Param("userId") UUID userId);

	long countByUserId(@Param("userId") UUID userId);

	int insert(TenantMembership membership);

	/**
	 * 只供启动引导（系统管理员）使用：把 (tenantId, userId) 设为 ACTIVE 且为主租户，并把该用户其他租户的主租户标记清掉。
	 * 注意：会把该成员身份从 DISABLED 改回 ACTIVE。
	 */
	int activateAsPrimary(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId);
}
