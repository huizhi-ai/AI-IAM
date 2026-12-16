package com.iam.dto;

import lombok.Data;

import java.util.List;

/** 委托修改角色。permissionCodes 只填直接授予的 MENU/BUTTON 码；null 表示不改权限，dataScope 为 null 表示不改范围。 */
@Data
public class DelegatedRoleUpdateRequest {

	private String name;
	private String description;
	private String dataScope;
	private List<String> permissionCodes;
}
