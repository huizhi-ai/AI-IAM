package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class AdminAuditLogResponse {

	private Long id;
	private String username;
	private UUID userId;
	private String targetTable;
	private String targetTableId;
	private String action;
	private String ip;
	private Object beforeSnapshot;
	private Object afterSnapshot;
	private Object diff;
	private OffsetDateTime createdAt;
}
