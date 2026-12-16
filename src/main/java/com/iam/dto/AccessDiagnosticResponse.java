package com.iam.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
public class AccessDiagnosticResponse {

	private UUID tenantId;
	private String tenantStatus;
	private UUID agentId;
	private String agentCode;
	private String agentStatus;
	private String delegationMode;
	private UUID actingUserId;
	private String actingUserStatus;
	private String membershipStatus;
	private String audience;
	private List<CheckItem> checks = new ArrayList<>();
	private List<String> entitledScopes = new ArrayList<>();
	private List<String> externalSystemsBound = new ArrayList<>();
	private boolean ready;

	@Data
	public static class CheckItem {
		private String code;
		private String label;
		private boolean passed;
		private String severity; // PASS | WARN | FAIL
		private String detail;

		public CheckItem(String code, String label, boolean passed, String severity, String detail) {
			this.code = code;
			this.label = label;
			this.passed = passed;
			this.severity = severity;
			this.detail = detail;
		}
	}
}
