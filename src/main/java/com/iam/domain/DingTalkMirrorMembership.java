package com.iam.domain;

import lombok.Data;

@Data
public class DingTalkMirrorMembership {

	private String dingUserid;
	private Long dingDeptId;
	private Boolean isLeader;
	private Integer deptOrder;
}
