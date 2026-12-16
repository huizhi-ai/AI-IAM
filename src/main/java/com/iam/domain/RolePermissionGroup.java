package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class RolePermissionGroup {

	private UUID roleId;
	private UUID groupId;
	private OffsetDateTime grantedAt;
}
