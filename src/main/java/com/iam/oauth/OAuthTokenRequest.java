package com.iam.oauth;

import lombok.Data;

@Data
public class OAuthTokenRequest {
	private String grantType;
	private String code;
	private String redirectUri;
	private String clientId;
	private String clientSecret;
	private String codeVerifier;
	private String refreshToken;
	private String audience;
	private String scope;
	/** RFC 8693：被换票的 portal access token。 */
	private String subjectToken;
	private String subjectTokenType;
}
