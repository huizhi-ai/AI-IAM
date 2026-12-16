package com.iam.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.UUID;

@Data
@AllArgsConstructor
public class DingTalkIdentityBindingResponse {

	private UUID userId;
	private String provider;
	private String subject;
	private String email;
}
