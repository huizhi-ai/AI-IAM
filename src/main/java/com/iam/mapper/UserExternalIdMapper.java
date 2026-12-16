package com.iam.mapper;

import com.iam.domain.UserExternalId;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface UserExternalIdMapper {

	UserExternalId find(@Param("tenantId") UUID tenantId, @Param("system") String system,
			@Param("externalId") String externalId);

	UserExternalId findByUser(@Param("userId") UUID userId, @Param("tenantId") UUID tenantId,
			@Param("system") String system);

	List<UserExternalId> findByUserId(@Param("userId") UUID userId);

	List<UserExternalId> findByTenantIdAndSystemAndUserIds(@Param("tenantId") UUID tenantId,
			@Param("system") String system, @Param("userIds") List<UUID> userIds);

	int insert(UserExternalId row);

	int updateExternalId(UserExternalId row);

	int delete(@Param("userId") UUID userId, @Param("tenantId") UUID tenantId, @Param("system") String system);
}
