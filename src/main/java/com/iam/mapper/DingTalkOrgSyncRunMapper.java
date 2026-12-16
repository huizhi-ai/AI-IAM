package com.iam.mapper;

import com.iam.domain.DingTalkOrgSyncRun;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface DingTalkOrgSyncRunMapper {

	int insert(DingTalkOrgSyncRun row);

	int update(DingTalkOrgSyncRun row);

	DingTalkOrgSyncRun findById(@Param("id") UUID id);

	DingTalkOrgSyncRun findLatest();

	DingTalkOrgSyncRun findLatestRunning();

	/** 管理台「同步记录」分页；triggerType / status 为空不过滤。 */
	List<DingTalkOrgSyncRun> findPage(@Param("triggerType") String triggerType, @Param("status") String status,
			@Param("offset") int offset, @Param("limit") int limit);

	long count(@Param("triggerType") String triggerType, @Param("status") String status);

	DingTalkOrgSyncRun findLatestByStatus(@Param("status") String status);
}
