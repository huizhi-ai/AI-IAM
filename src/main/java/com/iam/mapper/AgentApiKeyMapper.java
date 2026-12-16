package com.iam.mapper;

import com.iam.domain.AgentApiKey;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Mapper
public interface AgentApiKeyMapper {

	AgentApiKey findById(@Param("id") UUID id);

	AgentApiKey findByKeyHash(@Param("keyHash") String keyHash);

	List<AgentApiKey> findByTenantId(@Param("tenantId") UUID tenantId);

	List<AgentApiKey> findByAgentId(@Param("agentId") UUID agentId);

	int countActiveByTenantId(@Param("tenantId") UUID tenantId);

	int insert(AgentApiKey row);

	int revoke(@Param("id") UUID id, @Param("revokedAt") OffsetDateTime revokedAt);

	int revokeByAgentId(@Param("agentId") UUID agentId, @Param("revokedAt") OffsetDateTime revokedAt);

	int touchLastUsed(@Param("id") UUID id, @Param("lastUsedAt") OffsetDateTime lastUsedAt);
}
