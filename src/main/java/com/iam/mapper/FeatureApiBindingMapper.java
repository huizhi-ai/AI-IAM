package com.iam.mapper;

import com.iam.domain.Permission;
import com.iam.dto.PermissionCatalogLink;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface FeatureApiBindingMapper {

	List<Permission> findApisBySourceId(@Param("sourcePermissionId") UUID sourcePermissionId);

	List<Permission> findSourcesByApiId(@Param("apiPermissionId") UUID apiPermissionId);

	/** permissionId=源 MENU/BUTTON，code=绑定的 API code */
	List<PermissionCatalogLink> findAllSourceApiCodes();

	int deleteBySourceId(@Param("sourcePermissionId") UUID sourcePermissionId);

	int insert(@Param("sourcePermissionId") UUID sourcePermissionId, @Param("apiPermissionId") UUID apiPermissionId);
}
