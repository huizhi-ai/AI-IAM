package com.iam.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AccountLookupResponse {
	/** 账号是否已设置过登录密码（true=走输密码登录，false=自动走首次邮箱验证码激活）。 */
	private boolean activated;
}
