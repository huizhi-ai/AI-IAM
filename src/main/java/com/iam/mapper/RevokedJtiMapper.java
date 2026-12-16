package com.iam.mapper;

import com.iam.domain.RevokedJti;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RevokedJtiMapper {

	int insert(RevokedJti row);

	RevokedJti findByJti(@Param("jti") String jti);
}
