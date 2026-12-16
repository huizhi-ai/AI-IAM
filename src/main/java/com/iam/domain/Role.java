package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class Role {

	private UUID id;
	private UUID tenantId;
	private UUID appId;
	private String code;
	private String name;
	private String description;
	private String dataScope;
	private UUID includesRoleId;
	/** SYSTEM / ADMIN / USER，见 {@link com.iam.service.RoleSources}。 */
	private String source;
	/** 创建人 IAM 用户 id；迁移预置或历史角色为 null。 */
	private UUID createdBy;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
