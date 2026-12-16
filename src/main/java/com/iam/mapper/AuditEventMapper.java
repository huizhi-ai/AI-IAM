package com.iam.mapper;

import com.iam.domain.AuditEvent;
import com.iam.dto.AuditEventResponse;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface AuditEventMapper {

	int insert(AuditEvent event);

	List<AuditEventResponse> findRecent(
			@Param("tenantId") UUID tenantId,
			@Param("eventType") String eventType,
			@Param("success") Boolean success,
			@Param("limit") int limit,
			@Param("offset") int offset);

	long countRecent(
			@Param("tenantId") UUID tenantId,
			@Param("eventType") String eventType,
			@Param("success") Boolean success);
}
