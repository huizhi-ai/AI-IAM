package com.iam.mapper;

import com.iam.domain.Permission;
import com.iam.domain.PermissionGroup;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface PermissionGroupMapper {

	PermissionGroup findById(@Param("id") UUID id);

	PermissionGroup findByCode(@Param("code") String code);

	List<PermissionGroup> findAll();

	List<Permission> findPermissionsByGroupId(@Param("groupId") UUID groupId);

	List<PermissionGroup> findByRoleId(@Param("roleId") UUID roleId);

	int insert(PermissionGroup group);

	int update(PermissionGroup group);

	int deleteItemsByGroupId(@Param("groupId") UUID groupId);

	int insertItem(@Param("groupId") UUID groupId, @Param("permissionId") UUID permissionId);

	int deleteById(@Param("id") UUID id);
}
