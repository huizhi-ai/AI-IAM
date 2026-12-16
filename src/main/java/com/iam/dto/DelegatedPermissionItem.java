package com.iam.dto;

import lombok.Data;

@Data
public class DelegatedPermissionItem {

	private String code;
	private String name;
	private String kind;
	private boolean granted;
	/** 能否通过委托接口授予给自建角色；{@code <app>.sys.*} 管理码恒为 false（只能由内置负责人/管理员或 IAM 后台授予）。 */
	private boolean delegable;
}
