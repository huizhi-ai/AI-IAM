package com.iam.mapper;

import com.iam.domain.Agent;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface AgentMapper {

	Agent findById(@Param("id") UUID id);

	Agent findByTenantIdAndCode(@Param("tenantId") UUID tenantId, @Param("code") String code);

	List<Agent> findByTenantId(@Param("tenantId") UUID tenantId);

	int insert(Agent agent);

	int update(Agent agent);

	int updateStatus(@Param("id") UUID id, @Param("status") String status);

	int deleteById(@Param("id") UUID id);
}
