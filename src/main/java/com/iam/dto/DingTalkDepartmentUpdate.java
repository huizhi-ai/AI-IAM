package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 动态更新：普通字段非 null 才 SET；若要把列置为 '' 或 NULL，用 clearXxx（string）。
 * clearXxx 存在时（含 Java null 用 hasClearXxx=true）表示强制写入该值。
 */
@Data
public class DingTalkDepartmentUpdate {

	private Long dingDeptId;

	private Long parentDingDeptId;
	private String name;
	private Integer deptOrder;
	/** JSON 数组文本；null 表示本次不更新（如 department/get 失败时保留上次值）。 */
	private String managerUserids;
	private String status;
	private String remark;
	private OffsetDateTime syncedAt;

	private boolean hasClearParentDingDeptId;
	private Long clearParentDingDeptId;
	private boolean hasClearName;
	private String clearName;
	private boolean hasClearRemark;
	private String clearRemark;
}
