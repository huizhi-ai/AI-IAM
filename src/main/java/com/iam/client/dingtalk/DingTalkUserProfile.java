package com.iam.client.dingtalk;

public record DingTalkUserProfile(
		String subject,
		String unionId,
		String openId,
		String nick,
		String email,
		String mobile) {
}
