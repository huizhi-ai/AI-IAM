package com.iam.client.fxiaoke;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class FxiaokeCrmQueryResponse {

	private Integer errorCode;
	private String errorMessage;
	private JsonNode data;
}
