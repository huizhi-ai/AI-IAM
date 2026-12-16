package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class Permission {

	private UUID id;
	private String code;
	private String name;
	private String kind;
	/** 所属业务应用编码（对齐 apps.code）；null=平台/全局。 */
	private String appCode;
	private String description;
	/** ai | mcp（kind=SCOPE 时用于数据驱动网关权限目录）。 */
	private String gatewayAudience;
	private Boolean autoGrantOnAppAccess;
	private Boolean privilegedMachineOnly;
	private String riskLevel;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
