package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 管理台「定时任务」：定时同步配置、下次执行时间、运行状态。 */
@Data
public class DingTalkOrgSyncStatusResponse {

	private boolean orgSyncEnabled;
	/** 已启用且配置了 clientId/clientSecret（clientSecret 只报是否配置，不返回内容）。 */
	private boolean configured;
	private String cron;
	private String zone;
	private boolean scheduleEnabled;
	private OffsetDateTime nextRunAt;
	private String scheduleError;
	private boolean formalMappingEnabled;
	private String formalTenantCode;
	private long apiIntervalMs;
	private boolean running;
	private DingTalkOrgSyncRunResponse runningRun;
	private DingTalkOrgSyncRunResponse latestRun;
	private DingTalkOrgSyncRunResponse latestSuccessRun;
	/** 手动触发避开整点/半点前后多少分钟（0 = 不限制）。 */
	private int manualQuietMinutes;
	private boolean inQuietWindow;
	private long pendingChangeCount;
}
