package com.iam.oauth;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.iam.dto.LoginResponse;
import lombok.Builder;
import lombok.Value;

/** RFC 6749 token 响应；/oauth/token 不包 ApiResponse，方便标准 OIDC 客户端。 */
@Value
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class OAuthTokenResponse {

	@JsonProperty("access_token")
	String accessToken;
	@JsonProperty("token_type")
	String tokenType;
	@JsonProperty("expires_in")
	long expiresIn;
	@JsonProperty("refresh_token")
	String refreshToken;
	String scope;
	String audience;

	public static OAuthTokenResponse fromLogin(LoginResponse login, String scope, String audience) {
		return OAuthTokenResponse.builder()
				.accessToken(login.getAccessToken())
				.tokenType("Bearer")
				.expiresIn(login.getExpiresIn())
				.refreshToken(login.getRefreshToken())
				.scope(scope)
				.audience(audience)
				.build();
	}
}
