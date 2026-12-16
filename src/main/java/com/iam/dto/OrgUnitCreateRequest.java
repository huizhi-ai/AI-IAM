package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.UUID;

@Data
public class OrgUnitCreateRequest {
	@NotBlank(message = "code is required")
	private String code;
	@NotBlank(message = "name is required")
	private String name;
	private UUID parentId;
	private Integer sortOrder;
	private UUID leaderUserId;
}
