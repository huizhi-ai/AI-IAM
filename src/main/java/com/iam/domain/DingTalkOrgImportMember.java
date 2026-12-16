package com.iam.domain;

import lombok.Data;

import java.util.UUID;

/** 导入部门的钉钉成员基线：included=true 已导入；false = 管理员去掉/忽略的人。 */
@Data
public class DingTalkOrgImportMember {

	private UUID orgUnitId;
	private String dingUserid;
	private UUID userId;
	private Boolean included;
	/** 该 IAM 成员关系是否由导入（或应用「新成员」）新增；false = 导入前就已是成员，「离开」时不移除。 */
	private Boolean membershipAdded;
}
