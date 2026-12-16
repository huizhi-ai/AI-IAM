package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
public class OrgUnitResponse {
	private UUID id;
	private UUID tenantId;
	private UUID parentId;
	private String code;
	private String name;
	private String path;
	private Integer depth;
	private Integer sortOrder;
	private UUID leaderUserId;
	/** 来源钉钉部门；为空表示在 IAM 里手工维护。 */
	private Long dingDeptId;
	private String status;
	/** 直属成员数（ACTIVE 用户），仅部门树接口返回。 */
	private Long memberCount;
	/** 含所有下级部门的成员数（按用户去重，ACTIVE 用户），仅部门树接口返回。 */
	private Long totalMemberCount;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
	private List<OrgUnitResponse> children = new ArrayList<>();
}
