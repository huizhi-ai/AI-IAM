package com.iam.client.dingtalk;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class DingTalkOrgUserInfo {

	private String userid;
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
	private Boolean active;
	private Boolean admin;
	private Boolean boss;
	private List<Long> deptIdList = new ArrayList<>();
	private List<Long> leaderDeptIdList = new ArrayList<>();
	/** user/list 的 leader：是否为“本次查询的部门”的主管；null = 未返回。 */
	private Boolean leader;
	/** 直属主管 userid（manager_userid），钉钉后台未配置直属主管时不返回。 */
	private String managerUserid;
}
