package com.iam.client.fxiaoke;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class FxiaokeUserInfoByCodeResponse {

	private Integer errorCode;
	private String errorMessage;
	private String errorDescription;
	private String traceId;
	private String data;
}
