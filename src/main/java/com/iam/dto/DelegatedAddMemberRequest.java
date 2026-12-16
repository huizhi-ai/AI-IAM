package com.iam.dto;

import lombok.Data;

import java.util.List;

@Data
public class DelegatedAddMemberRequest {

	private String email;
	private List<String> roleCodes;
}
