package com.iam.dto;

import lombok.Data;

import java.util.UUID;

@Data
public class OrgUnitUpdateRequest {
	private String code;
	private String name;
	private UUID parentId;
	private Integer sortOrder;
	private UUID leaderUserId;
	/** true=清空负责人；不能与 leaderUserId 同时给。 */
	private Boolean clearLeader;
	/** true=移回顶级（parentId 为空仍表示不改上级）；不能与 parentId 同时给。 */
	private Boolean moveToRoot;
}
