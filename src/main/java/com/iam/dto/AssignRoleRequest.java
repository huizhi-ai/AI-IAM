package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.UUID;

@Data
public class AssignRoleRequest {
	@NotNull(message = "tenantId is required")
	private UUID tenantId;
	@NotBlank(message = "roleCode is required")
	private String roleCode;
	/** Optional; when set, resolves an app-scoped role. */
	private String appCode;
}
