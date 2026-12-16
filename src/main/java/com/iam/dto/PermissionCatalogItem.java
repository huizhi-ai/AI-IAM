package com.iam.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
public class PermissionCatalogItem {

	private UUID id;
	private String code;
	private String name;
	private String kind;
	private String appCode;
	private String description;
	private List<String> groupCodes = new ArrayList<>();
	private List<String> roleCodes = new ArrayList<>();
	private List<String> userNames = new ArrayList<>();
}
