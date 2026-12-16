package com.iam.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class PermissionGroupUpdateRequest {
	private String name;
	private String description;
	private List<String> permissionCodes = new ArrayList<>();
}
