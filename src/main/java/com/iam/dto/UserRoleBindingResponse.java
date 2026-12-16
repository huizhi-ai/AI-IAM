package com.iam.dto;

import lombok.Data;

import java.util.UUID;

/** 用户角色绑定（带 app 上下文）。appCode/appName 为 null 表示租户级角色。 */
@Data
public class UserRoleBindingResponse {
	private UUID tenantId;
	private String tenantCode;
	private String roleCode;
	private String roleName;
	private String appCode;
	private String appName;
}
