package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class DingTalkOrgSyncRun {

	private UUID id;
	private String triggerType;
	private String status;
	private OffsetDateTime startedAt;
	private OffsetDateTime finishedAt;
	private Integer deptUpserted;
	private Integer userUpserted;
	private Integer deptDisabled;
	private Integer userDisabled;
	private Integer apiCalls;
	private String errorMessage;
	/** 手动触发人（定时任务为 NULL）。 */
	private java.util.UUID triggeredBy;
	private String triggeredByName;
	/** 正式表映射统计；映射关闭或失败时为 NULL。 */
	private Integer unitsCreated;
	private Integer unitsUpdated;
	private Integer unitsDisabled;
	private Integer usersMatched;
	private Integer membershipsAdded;
	private Integer membershipsRemoved;
	/** 本次新发现的导入部门「待确认变更」条数。 */
	private Integer pendingChanges;
}
