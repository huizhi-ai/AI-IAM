package com.iam.dto;

import lombok.Data;

/** 自助修改个人资料（展示名/手机号）。邮箱与用户名不在此改。 */
@Data
public class UpdateMeRequest {
	private String displayName;
	private String phone;
}
