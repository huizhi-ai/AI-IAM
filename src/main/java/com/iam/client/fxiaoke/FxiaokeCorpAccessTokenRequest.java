package com.iam.client.fxiaoke;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class FxiaokeCorpAccessTokenRequest {

	private String appId;
	private String appSecret;
	private String permanentCode;
	private String grantType = "app_secret";
}
