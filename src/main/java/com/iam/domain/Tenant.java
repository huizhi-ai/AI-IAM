package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class Tenant {

	private UUID id;
	private String code;
	private String name;
	private String status;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
