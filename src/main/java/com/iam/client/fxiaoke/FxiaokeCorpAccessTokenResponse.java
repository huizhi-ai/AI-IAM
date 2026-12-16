package com.iam.client.fxiaoke;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import org.springframework.util.StringUtils;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class FxiaokeCorpAccessTokenResponse {

	private Integer errorCode;
	private String errorMessage;
	private String corpAccessToken;
	private String corpId;

	public boolean hasRequiredFields() {
		return StringUtils.hasText(corpAccessToken) && StringUtils.hasText(corpId);
	}
}
