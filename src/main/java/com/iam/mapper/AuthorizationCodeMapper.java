package com.iam.mapper;

import com.iam.domain.AuthorizationCode;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.UUID;

@Mapper
public interface AuthorizationCodeMapper {

	int insert(AuthorizationCode row);

	AuthorizationCode findByCodeHash(@Param("codeHash") String codeHash);

	int consume(@Param("id") UUID id, @Param("now") OffsetDateTime now);
}
