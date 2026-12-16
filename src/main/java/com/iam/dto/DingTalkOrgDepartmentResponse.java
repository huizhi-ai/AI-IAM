package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class DingTalkOrgDepartmentResponse {

	private UUID id;
	private Long dingDeptId;
	private Long parentDingDeptId;
	private String name;
	private Integer deptOrder;
	private String status;
	private String remark;
	private OffsetDateTime syncedAt;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
