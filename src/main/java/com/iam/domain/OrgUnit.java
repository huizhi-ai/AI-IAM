package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class OrgUnit {

	private UUID id;
	private UUID tenantId;
	private UUID parentId;
	private String code;
	private String name;
	private String path;
	private Integer depth;
	private Integer sortOrder;
	private UUID leaderUserId;
	/** 来源钉钉部门 dept_id；NULL = 手工维护的部门。 */
	private Long dingDeptId;
	private String status;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
