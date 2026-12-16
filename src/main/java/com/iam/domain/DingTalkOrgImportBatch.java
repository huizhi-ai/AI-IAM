package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class DingTalkOrgImportBatch {

	private UUID id;
	private UUID tenantId;
	private UUID operatorUserId;
	private String operatorName;
	private String status;
	private OffsetDateTime startedAt;
	private OffsetDateTime finishedAt;
	private Integer unitsCreated;
	private Integer unitsLinked;
	private Integer usersCreated;
	private Integer usersLinked;
	private Integer usersSkipped;
	private Integer membershipsAdded;
	/** JSON 明细（每个部门 / 每个人的结果与跳过原因）。 */
	private String detail;
	private String errorMessage;
}
