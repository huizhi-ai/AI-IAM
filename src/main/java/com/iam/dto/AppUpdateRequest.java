package com.iam.dto;

import lombok.Data;

@Data
public class AppUpdateRequest {
	private String code;
	private String name;
	private String description;
	private String iconUrl;
	private Integer sortOrder;
	private Boolean enabled;
}
