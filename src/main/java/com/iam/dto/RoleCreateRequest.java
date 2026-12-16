package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;
import java.util.UUID;

@Data
public class RoleCreateRequest {
	@NotBlank(message = "code is required")
	private String code;
	@NotBlank(message = "name is required")
	private String name;
	private String description;
	private String dataScope;
	private UUID appId;
	private UUID includesRoleId;
	/** 可选：创建时直接授予的 MENU/BUTTON。 */
	private List<String> permissionCodes;
	/** 可选：创建时挂上的权限套餐组。 */
	private List<String> permissionGroupCodes;
}
