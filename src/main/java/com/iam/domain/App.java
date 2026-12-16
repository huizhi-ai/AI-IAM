package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class App {

	private UUID id;
	private UUID tenantId;
	private String code;
	private String name;
	private String description;
	private String iconUrl;
	private Integer sortOrder;
	private Boolean enabled;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
