package com.iam.dto;

import com.iam.domain.DingTalkOrgImportBatch;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
public class DingTalkOrgImportResultResponse {

	private DingTalkOrgImportBatch batch;
	private List<UnitResult> units = new ArrayList<>();
	private List<UserResult> users = new ArrayList<>();

	@Data
	public static class UnitResult {
		private Long dingDeptId;
		private String dingName;
		private UUID orgUnitId;
		private String name;
		private String path;
		/** CREATED / LINKED / REUSED（该钉钉部门之前已导入过）。 */
		private String action;
		/** 是否把钉钉 dept_id 写到了 org_units.ding_dept_id（该钉钉部门已关联别的 IAM 部门时不写）。 */
		private boolean dingDeptIdRecorded;
		private String note;
	}

	@Data
	public static class UserResult {
		private String dingUserid;
		private String name;
		private Long dingDeptId;
		private UUID orgUnitId;
		/** LINKED / CREATED / SKIPPED。 */
		private String action;
		private String reason;
		private UUID iamUserId;
		private String email;
		private boolean membershipAdded;
	}
}
