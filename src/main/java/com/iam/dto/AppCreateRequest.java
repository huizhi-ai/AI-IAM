package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class AppCreateRequest {
	@NotBlank(message = "code is required")
	private String code;
	@NotBlank(message = "name is required")
	private String name;
	private String description;
	private String iconUrl;
	private Integer sortOrder;
	private Boolean enabled;
}
