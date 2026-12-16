package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class PermissionGroupCreateRequest {
	@NotBlank(message = "code is required")
	private String code;
	@NotBlank(message = "name is required")
	private String name;
	private String description;
	private List<String> permissionCodes = new ArrayList<>();
}
