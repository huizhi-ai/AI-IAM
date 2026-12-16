package com.iam.dto;

import lombok.Data;

import java.util.List;
import java.util.UUID;

@Data
public class DelegatedMemberLookupResponse {

	private boolean found;
	/** 兼容字段：角色成员与组织架构无关，找到本租户在职用户时恒为 true（旧版本表示「在操作人部门范围内」）。 */
	private boolean inScope;
	private boolean authorized;
	private boolean privileged;
	private UUID userId;
	private String email;
	private String displayName;
	private List<String> roleCodes;
	private String message;
}
