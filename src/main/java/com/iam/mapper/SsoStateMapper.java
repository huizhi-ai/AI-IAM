package com.iam.mapper;

import com.iam.domain.SsoState;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;

@Mapper
public interface SsoStateMapper {

	int insert(SsoState state);

	SsoState findByState(@Param("state") String state);

	int consume(@Param("state") String state, @Param("now") OffsetDateTime now);
}
