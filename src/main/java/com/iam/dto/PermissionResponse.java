package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
public class PermissionResponse {
	private UUID id;
	private String code;
	private String name;
	private String kind;
	/** 所属应用编码（apps.code）；空=平台/全局。 */
	private String appCode;
	private String description;
	private String gatewayAudience;
	private Boolean autoGrantOnAppAccess;
	private Boolean privilegedMachineOnly;
	private String riskLevel;
	/** MENU/BUTTON 绑定的 API 权限码；其它 kind 为空。 */
	private List<String> apiBindingCodes = new ArrayList<>();
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
