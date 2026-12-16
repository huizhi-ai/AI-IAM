package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class ClientScope {

	private UUID clientId;
	private UUID permissionId;
	private OffsetDateTime createdAt;
}
