package com.iam.mapper;

import com.iam.domain.RefreshToken;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.UUID;

@Mapper
public interface RefreshTokenMapper {

	RefreshToken findByTokenHash(@Param("tokenHash") String tokenHash);

	RefreshToken findActiveChildByParentId(@Param("parentId") UUID parentId);

	int insert(RefreshToken refreshToken);

	int revoke(@Param("id") UUID id);

	int revokeByFamilyId(@Param("familyId") UUID familyId);

	/** 登出：作废该用户在当前租户下所有未过期 refresh。 */
	int revokeByUserAndTenant(@Param("userId") UUID userId, @Param("tenantId") UUID tenantId);
}
