package com.iam.dto;

import lombok.Data;

import java.util.List;

@Data
public class DelegatedReplaceRolesRequest {

	private List<String> roleCodes;
}
