package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 导入页左侧钉钉组织树：来自本地镜像表（上次同步的快照），打开页面不会调用钉钉接口。 */
@Data
public class DingTalkOrgTreeResponse {

	private UUID tenantId;
	/** 快照时间 = 最近一次成功同步的结束时间；从未同步过为 null。 */
	private OffsetDateTime snapshotAt;
	private List<Dept> depts = new ArrayList<>();
	private List<UserNode> users = new ArrayList<>();

	@Data
	public static class Dept {
		private Long dingDeptId;
		private Long parentDingDeptId;
		private String name;
		private Integer order;
		private int directUserCount;
		/** 已通过管理台导入到本租户的 IAM 部门。 */
		private UUID importedOrgUnitId;
		private String importedOrgUnitName;
		private String importedOrgUnitPath;
		/** org_units.ding_dept_id 指向它的 IAM 部门（自动同步托管或人工关联），供参考。 */
		private UUID linkedOrgUnitId;
		private String linkedOrgUnitName;
		private UUID linkedOrgUnitTenantId;
	}

	@Data
	public static class UserNode {
		private String dingUserid;
		private String name;
		private String title;
		private String email;
		private String orgEmail;
		private boolean hasUnionId;
		private List<Long> deptIds = new ArrayList<>();
		private List<Long> leaderDeptIds = new ArrayList<>();
		/** 已匹配到的 IAM 用户（unionId 优先，其次邮箱）；null = 导入时需要新建。 */
		private UUID iamUserId;
		private String iamDisplayName;
		private String iamEmail;
		private String iamStatus;
		private String matchedBy;
		private boolean inTenant;
		/** 邮箱命中多个 IAM 用户等无法自动处理的情况。 */
		private String problem;
	}
}
