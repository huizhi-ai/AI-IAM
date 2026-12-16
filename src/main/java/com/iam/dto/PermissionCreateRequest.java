package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class PermissionCreateRequest {
	@NotBlank(message = "code is required")
	private String code;
	@NotBlank(message = "name is required")
	private String name;
	@NotBlank(message = "kind is required")
	private String kind;
	/** 所属应用编码（apps.code）；空=平台/全局。 */
	private String appCode;
	private String description;
	/** 仅 kind=SCOPE 时有效：ai | mcp；空=不加入网关 Scope 目录。 */
	private String gatewayAudience;
	private Boolean autoGrantOnAppAccess;
	private Boolean privilegedMachineOnly;
	/** READ | PROPOSE | WRITE | PRIVILEGED */
	private String riskLevel;
}
