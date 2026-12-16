package com.iam.mapper;

import com.iam.domain.AdminAuditLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface AdminAuditLogMapper {

	int insert(AdminAuditLog log);

	List<AdminAuditLog> findRecent(@Param("targetTable") String targetTable,
			@Param("action") String action,
			@Param("username") String username,
			@Param("limit") int limit,
			@Param("offset") int offset);

	/** 与 {@link #findRecent} 相同筛选条件下的总条数（分页 total）。 */
	long countRecent(@Param("targetTable") String targetTable,
			@Param("action") String action,
			@Param("username") String username);
}
