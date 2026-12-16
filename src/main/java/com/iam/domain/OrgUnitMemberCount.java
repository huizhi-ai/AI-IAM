package com.iam.domain;

import lombok.Data;

import java.util.UUID;

/** 部门人数：direct=直属成员，total=含所有下级部门（按用户去重）。只算 ACTIVE 用户。 */
@Data
public class OrgUnitMemberCount {

	private UUID orgUnitId;
	private long directCount;
	private long totalCount;
}
