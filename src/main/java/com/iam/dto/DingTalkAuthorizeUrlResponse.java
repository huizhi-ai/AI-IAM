package com.iam.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class DingTalkAuthorizeUrlResponse {

	private String authorizeUrl;
	private String state;
}
