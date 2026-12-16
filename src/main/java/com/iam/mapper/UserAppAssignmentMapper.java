package com.iam.mapper;

import com.iam.domain.App;
import com.iam.domain.UserAppAssignment;
import com.iam.dto.AssignedAppResponse;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface UserAppAssignmentMapper {

	UserAppAssignment findByTenantIdAndUserIdAndAppId(@Param("tenantId") UUID tenantId,
			@Param("userId") UUID userId, @Param("appId") UUID appId);

	List<App> findAssignedAppsByTenantIdAndUserId(@Param("tenantId") UUID tenantId,
			@Param("userId") UUID userId);

	/** 用户已开通应用的 code（跨租户，平台管理员视角）。 */
	List<String> findAssignedAppCodesByUserId(@Param("userId") UUID userId);

	/** 用户已开通应用（带租户维度）。 */
	List<AssignedAppResponse> findAssignedAppDetailsByUserId(@Param("userId") UUID userId);

	int insert(UserAppAssignment assignment);

	int delete(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId, @Param("appId") UUID appId);

	/** 租户内已开通该应用、且用户与租户成员身份均有效的 userId。 */
	List<UUID> findAssignedUserIds(@Param("tenantId") UUID tenantId, @Param("appId") UUID appId);

}
