package com.iam.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
public class PermissionCatalogTenant {

	private UUID tenantId;
	private String tenantName;
	private String tenantCode;
	private List<PermissionCatalogItem> permissions = new ArrayList<>();
}
