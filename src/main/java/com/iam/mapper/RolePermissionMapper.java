package com.iam.mapper;

import com.iam.domain.RolePermission;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface RolePermissionMapper {

	List<RolePermission> findByRoleId(@Param("roleId") UUID roleId);

	RolePermission findByRoleIdAndPermissionId(@Param("roleId") UUID roleId,
			@Param("permissionId") UUID permissionId);

	int insert(RolePermission rolePermission);

	int delete(@Param("roleId") UUID roleId, @Param("permissionId") UUID permissionId);

	int deleteByRoleId(@Param("roleId") UUID roleId);
}
