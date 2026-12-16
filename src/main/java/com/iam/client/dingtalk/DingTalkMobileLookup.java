package com.iam.client.dingtalk;

/** 钉钉按手机号查询结果（企业内部接口）。unionId 优先用作 federated_identity 的 subject。 */
public record DingTalkMobileLookup(
		String unionId,
		String openId,
		String userid,
		String name,
		String email,
		String mobile) {
}
