package com.iam.domain;

import lombok.Data;

/** 钉钉镜像员工的精简视图（导入页组织树用）。 */
@Data
public class DingTalkMirrorUser {

	private String dingUserid;
	private String unionId;
	private String name;
	private String email;
	private String orgEmail;
	private String title;
	private String jobNumber;
	private String status;
}
