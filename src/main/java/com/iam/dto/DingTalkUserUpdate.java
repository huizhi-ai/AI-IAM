package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 动态更新：普通字段非 null 才 SET；若要把列置为 '' 或 NULL，用 clearXxx（string）+ hasClearXxx。
 */
@Data
public class DingTalkUserUpdate {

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
	private String managerUserid;
	private String status;
	private String remark;
	private OffsetDateTime syncedAt;

	private boolean hasClearUnionId;
	private String clearUnionId;
	private boolean hasClearOpenId;
	private String clearOpenId;
	private boolean hasClearName;
	private String clearName;
	private boolean hasClearMobile;
	private String clearMobile;
	private boolean hasClearEmail;
	private String clearEmail;
	private boolean hasClearOrgEmail;
	private String clearOrgEmail;
	private boolean hasClearJobNumber;
	private String clearJobNumber;
	private boolean hasClearTitle;
	private String clearTitle;
	private boolean hasClearManagerUserid;
	private String clearManagerUserid;
	private boolean hasClearAvatar;
	private String clearAvatar;
	private boolean hasClearHiredDate;
	private String clearHiredDate;
	private boolean hasClearRemark;
	private String clearRemark;
}
