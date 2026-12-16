package com.iam.domain;

import lombok.Data;

/** 钉钉镜像部门的精简视图（导入页组织树用）。 */
@Data
public class DingTalkMirrorDept {

	private Long dingDeptId;
	private Long parentDingDeptId;
	private String name;
	private Integer deptOrder;
	private String status;
}
