package com.iam.mapper;

import com.iam.domain.Tenant;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface TenantMapper {

	Tenant findById(@Param("id") UUID id);

	Tenant findByCode(@Param("code") String code);

	List<Tenant> findAll();

	int insert(Tenant tenant);

	int update(Tenant tenant);

	int updateStatus(@Param("id") UUID id, @Param("status") String status);
}
