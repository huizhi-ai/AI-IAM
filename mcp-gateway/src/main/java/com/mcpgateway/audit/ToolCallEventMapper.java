package com.mcpgateway.audit;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface ToolCallEventMapper {

	int insert(ToolCallEvent event);

	List<ToolCallEvent> findRecent(
			@Param("tenantId") UUID tenantId,
			@Param("toolName") String toolName,
			@Param("jti") String jti,
			@Param("success") Boolean success,
			@Param("limit") int limit,
			@Param("offset") int offset);

	long countRecent(
			@Param("tenantId") UUID tenantId,
			@Param("toolName") String toolName,
			@Param("jti") String jti,
			@Param("success") Boolean success);
}
