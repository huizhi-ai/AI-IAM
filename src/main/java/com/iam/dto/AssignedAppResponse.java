package com.iam.dto;

import lombok.Data;

import java.util.UUID;

/** 用户已开通应用（带租户维度，便于跨租户勾选展示）。 */
@Data
public class AssignedAppResponse {
	private UUID tenantId;
	private String tenantCode;
	private String tenantName;
	private UUID appId;
	private String appCode;
	private String appName;
}
