package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 导入部门在钉钉侧的变化，等待管理员确认；绝不自动应用。 */
@Data
public class DingTalkOrgImportPendingChange {

	public static final String DEPT_RENAMED = "DEPT_RENAMED";
	public static final String DEPT_MOVED = "DEPT_MOVED";
	public static final String DEPT_REMOVED = "DEPT_REMOVED";
	public static final String MEMBER_JOINED = "MEMBER_JOINED";
	public static final String MEMBER_LEFT = "MEMBER_LEFT";

	public static final String PENDING = "PENDING";
	public static final String APPLIED = "APPLIED";
	public static final String DISMISSED = "DISMISSED";
	public static final String OBSOLETE = "OBSOLETE";

	private UUID id;
	private UUID tenantId;
	private UUID orgUnitId;
	private Long dingDeptId;
	private String changeType;
	/** 部门级变更为 ''；成员变更为钉钉 userid。 */
	private String subjectKey;
	private String dingUserid;
	private String summary;
	private String oldValue;
	private String newValue;
	private String status;
	private OffsetDateTime detectedAt;
	private UUID detectedRunId;
	private UUID resolvedBy;
	private OffsetDateTime resolvedAt;
	private String resolutionNote;

	// 只读：JOIN org_units
	private String orgUnitName;
	private String orgUnitPath;
}
