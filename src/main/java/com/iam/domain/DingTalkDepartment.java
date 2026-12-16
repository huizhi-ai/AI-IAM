package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class DingTalkDepartment {

	private UUID id;
	private Long dingDeptId;
	private Long parentDingDeptId;
	private String name;
	private Integer deptOrder;
	/** 部门主管 userid 列表（JSON 数组文本）；NULL = 从未取到。 */
	private String managerUserids;
	private String status;
	private String remark;
	private OffsetDateTime syncedAt;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
