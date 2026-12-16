package com.iam.client.fxiaoke;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class FxiaokeUserInfoByCodeRequest {

	private String appId;
	private String appSecret;
	private String code;
}
