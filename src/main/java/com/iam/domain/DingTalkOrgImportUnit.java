package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 管理台从钉钉导入（或并入已有部门）的正式部门，及其钉钉基线。 */
@Data
public class DingTalkOrgImportUnit {

	public static final String MODE_CREATED = "CREATED";
	public static final String MODE_LINKED = "LINKED";

	private UUID orgUnitId;
	private UUID tenantId;
	private Long dingDeptId;
	private String importMode;
	/** 钉钉部门名基线（最后一次导入/确认时的钉钉名称，不是 IAM 里的名称）。 */
	private String dingName;
	private Long dingParentDeptId;
	private String dingStatus;
	private Boolean protectedUnit;
	private UUID batchId;
	private UUID importedBy;
	private OffsetDateTime importedAt;
	private OffsetDateTime updatedAt;

	// 只读：JOIN org_units
	private String orgUnitName;
	private String orgUnitPath;
	private String orgUnitStatus;
}
