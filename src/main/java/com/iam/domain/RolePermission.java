package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class RolePermission {

	private UUID roleId;
	private UUID permissionId;
	private OffsetDateTime grantedAt;
}
