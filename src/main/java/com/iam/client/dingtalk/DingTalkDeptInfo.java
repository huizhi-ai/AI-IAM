package com.iam.client.dingtalk;

import lombok.Data;

import java.util.List;

@Data
public class DingTalkDeptInfo {

	private long deptId;
	private Long parentId;
	private String name;
	private Integer order;
	/**
	 * department/get 的 dept_manager_userid_list（部门主管 userid，钉钉允许多个，按钉钉返回顺序）。
	 * null = 未取到（listsub 不含该字段，或 department/get 失败）；空列表 = 钉钉明确返回无主管。
	 */
	private List<String> managerUserids;
}
