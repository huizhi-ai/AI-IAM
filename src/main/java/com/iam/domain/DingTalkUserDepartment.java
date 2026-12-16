package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;

@Data
public class DingTalkUserDepartment {

	private String dingUserid;
	private Long dingDeptId;
	private Boolean isLeader;
	private Integer deptOrder;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
