package com.iam.mapper;

import com.iam.domain.Credential;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.UUID;

@Mapper
public interface CredentialMapper {

	Credential findByUserIdAndType(@Param("userId") UUID userId, @Param("type") String type);

	int insert(Credential credential);

	int updateSecretHash(Credential credential);
}
