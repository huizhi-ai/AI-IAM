package com.iam.mapper;

import com.iam.domain.Permission;
import com.iam.domain.PermissionGroup;
import com.iam.dto.PermissionCatalogLink;
import com.iam.dto.PermissionRoleBinding;
import com.iam.dto.PermissionUserBinding;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface PermissionMapper {

	Permission findById(@Param("id") UUID id);

	Permission findByCode(@Param("code") String code);

	List<Permission> findAll();

	List<Permission> findGatewayScopes();

	List<PermissionCatalogLink> findCatalogTenants();

	List<PermissionCatalogLink> findCatalogGroups();

	List<PermissionCatalogLink> findCatalogRoles();

	List<PermissionCatalogLink> findCatalogUsers();

	List<PermissionGroup> findGroupsByPermissionId(@Param("permissionId") UUID permissionId);

	List<PermissionRoleBinding> findBoundRolesByPermissionId(@Param("permissionId") UUID permissionId);

	List<PermissionUserBinding> findUsersByPermissionId(@Param("permissionId") UUID permissionId);

	/**
	 * 租户内已开通应用、用户与成员均 ACTIVE，且有效权限含指定 code 的 userId
	 *（角色直接 / 权限组 / includes_role 向上继承；不含 feature_api_bindings）。
	 */
	List<UUID> findActiveAssignedUserIdsByPermissionCode(@Param("tenantId") UUID tenantId,
			@Param("appId") UUID appId, @Param("permissionCode") String permissionCode);

	List<Permission> findByTenantIdAndUserId(@Param("tenantId") UUID tenantId,
			@Param("userId") UUID userId);

	List<Permission> findByTenantIdAndUserIdForApp(@Param("tenantId") UUID tenantId,
			@Param("userId") UUID userId, @Param("appId") UUID appId);

	List<Permission> findByClientId(@Param("clientId") UUID clientId);

	List<Permission> findByRoleId(@Param("roleId") UUID roleId);

	int insert(Permission permission);

	int update(Permission permission);

	int deleteById(@Param("id") UUID id);

	/** 删除前锁住权限行：并发往角色 / 权限组 / 客户端上挂这个权限码时，外键检查会等锁，删除后失败。 */
	Permission findByIdForUpdate(@Param("id") UUID id);

	/** 直接绑定该权限码的角色（不含经权限组、继承得到的）。 */
	List<PermissionRoleBinding> findDirectRolesByPermissionId(@Param("permissionId") UUID permissionId);

	/** scope 里包含该权限码的 OAuth 客户端 client_id。 */
	List<String> findClientIdsByPermissionId(@Param("permissionId") UUID permissionId);

	/** scope 里包含该权限码、尚未吊销的 Agent API Key，展示为「名称 (前缀)」。 */
	List<String> findActiveAgentKeyLabelsByScope(@Param("code") String code);

	/** 角色的有效权限：直接绑定 + 权限组，不含 includes_role 继承。 */
	List<Permission> findEffectiveByRoleId(@Param("roleId") UUID roleId);

	/** 已归属该应用 code 的权限码数量（用于拒绝改 apps.code）。 */
	long countByAppCode(@Param("appCode") String appCode);

}
