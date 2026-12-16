package com.iam.mapper;

import com.iam.domain.Role;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface RoleMapper {

	Role findById(@Param("id") UUID id);

	Role findByTenantIdAndCode(@Param("tenantId") UUID tenantId, @Param("code") String code);

	Role findByTenantIdAndAppIdAndCode(@Param("tenantId") UUID tenantId, @Param("appId") UUID appId,
			@Param("code") String code);

	List<Role> findByTenantId(@Param("tenantId") UUID tenantId);

	List<Role> findByTenantIdAndUserId(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId);

	List<Role> findByTenantIdAndUserIdForApp(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId,
			@Param("appId") UUID appId);

	List<Role> findByUserId(@Param("userId") UUID userId);

	/** 带 app 上下文的用户角色绑定（管理台展示用）。 */
	List<com.iam.dto.UserRoleBindingResponse> findBindingsByUserId(@Param("userId") UUID userId);

	int insert(Role role);

	int update(Role role);

	/** 删除前锁住角色行：并发的 user_roles 插入要等外键检查，删除后会因外键失败，不会被级联悄悄删掉。 */
	Role findByIdForUpdate(@Param("id") UUID id);

	/** 持有该角色的用户数（跨租户、跨 app 绑定，按用户去重）。 */
	long countAssignedUsers(@Param("roleId") UUID roleId);

	/** 租户下每个角色的成员数，按用户去重。没有成员的角色不会出现。 */
	List<com.iam.dto.RoleMemberCount> countMembersByTenant(@Param("tenantId") UUID tenantId);

	/** 持有该角色的部分用户展示名，用于拒绝原因。 */
	List<String> findAssignedUserNames(@Param("roleId") UUID roleId, @Param("limit") int limit);

	/** 通过 includes_role_id 继承了该角色的角色。 */
	List<Role> findByIncludesRoleId(@Param("roleId") UUID roleId);

	int deleteById(@Param("id") UUID id);
}
