package com.iam.dto;

import lombok.Data;

/** 管理台「开通用户」弹窗用钉钉手机号查询返回。unionId 可选填回输入框，保存时绑定。 */
@Data
public class DingTalkLookupResponse {
	private String unionId;
	private String name;
	private String email;
	private String mobile;
}
