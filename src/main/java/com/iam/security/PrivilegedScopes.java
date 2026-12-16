package com.iam.security;

/**
 * 仅机器路径（Agent Key）可持有的 SCOPE。人票换票与租户 RBAC 不得签发。
 */
public final class PrivilegedScopes {

	public static final String WORKFLOW_INVOKE = "ai.workflow.invoke";

	private PrivilegedScopes() {
	}

	public static boolean isPrivileged(String code) {
		return WORKFLOW_INVOKE.equals(code);
	}

	public static boolean isHumanGrantable(String code) {
		return code != null && !isPrivileged(code);
	}
}
