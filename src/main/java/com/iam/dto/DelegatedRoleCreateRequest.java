package com.iam.dto;

import lombok.Data;

import java.util.List;
import java.util.UUID;

/** 委托新建角色。code 由 IAM 生成；copyFromRoleId 对应原型「复制权限自」。 */
@Data
public class DelegatedRoleCreateRequest {

	private String name;
	private String description;
	private String dataScope;
	private List<String> permissionCodes;
	private UUID copyFromRoleId;
}
