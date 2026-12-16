package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class AdminAuditLog {

	private Long id;
	private String username;
	private UUID userId;
	private String targetTable;
	private String targetTableId;
	private String action;
	private String ip;
	private String beforeSnapshot;
	private String afterSnapshot;
	private String diff;
	private OffsetDateTime createdAt;
}
