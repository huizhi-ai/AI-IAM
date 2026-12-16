package com.iam.dto;

import lombok.Data;

@Data
public class GatewayScopeItem {
	private String code;
	private String name;
	private String description;
	private String audience;
	private String appCode;
	private String riskLevel;
	private boolean privilegedMachineOnly;
	private boolean entitled;
	private String reason;
}
