package com.iam.dto;

import lombok.Data;
import lombok.ToString;

/** 待确认变更：应用 / 忽略。 */
@Data
public class DingTalkOrgChangeActionRequest {

	/** 「新成员」应用时，IAM 里没有此人则用它新建账号；不发邮件。绝不写日志。 */
	@ToString.Exclude
	private String initialPassword;
	private String note;
}
