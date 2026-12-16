package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Data
public class DingTalkOrgUserResponse {

	private UUID id;
	private String dingUserid;
	private String unionId;
	private String openId;
	private String name;
	private String mobile;
	private String email;
	private String orgEmail;
	private String jobNumber;
	private String title;
	private String avatar;
	private String hiredDate;
	private Boolean dingActive;
	private Boolean admin;
	private Boolean boss;
	private String status;
	private String remark;
	private OffsetDateTime syncedAt;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
	private List<Long> dingDeptIds;
}
