package com.iam.mapper;

import com.iam.domain.FederatedIdentity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface FederatedIdentityMapper {

	FederatedIdentity findByProviderAndSubject(@Param("provider") String provider,
			@Param("subject") String subject);

	List<FederatedIdentity> findByUserId(@Param("userId") UUID userId);

	List<FederatedIdentity> findProvidersByUserIds(@Param("ids") List<UUID> ids);

	int insert(FederatedIdentity identity);

	int updateProfile(FederatedIdentity identity);

	int deleteByUserIdAndProvider(@Param("userId") UUID userId, @Param("provider") String provider);
}
