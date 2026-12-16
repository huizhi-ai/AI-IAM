package com.iam.mapper;

import com.iam.domain.RolePermissionGroup;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface RolePermissionGroupMapper {

	List<RolePermissionGroup> findByRoleId(@Param("roleId") UUID roleId);

	List<String> findRoleCodesByGroupId(@Param("groupId") UUID groupId);

	int insert(RolePermissionGroup row);

	int deleteByRoleId(@Param("roleId") UUID roleId);

	int deleteByGroupId(@Param("groupId") UUID groupId);
}
