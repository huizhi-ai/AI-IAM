package com.iam.dto;

import lombok.Data;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 某用户在某应用下的实时授权快照（只含该应用前缀的权限码）。 */
@Data
public class AppUserAccessResponse {
	private UUID userId;
	private UUID tenantId;
	private String app;
	private List<String> roles;
	private List<String> permissions;
	private String dataScope;
	/**
	 * 按模块的数据范围（新增字段，{@code dataScope} 含义不变）：模块 key → 范围；
	 * 用户没有任何角色带该模块权限码时为 null。模块名来自权限码的第一段，例如 {@code tasks}、{@code records}。
	 */
	private Map<String, String> dataScopes;
	private List<UUID> orgUnitIds;
}
