package com.iam.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 租户内具备指定应用权限码的活跃成员（不按调用方数据范围裁剪）。
 * 仅含：用户 ACTIVE、租户成员 ACTIVE、已开通该应用，且有效权限含 {@code permissionCode}
 * （角色直接授权 / 权限组 / includes_role 继承）。
 * {@code externalUserIds} 是这些用户在该应用下已写回的外部账号 id。
 */
@Data
public class AppUsersByPermissionResponse {
	private UUID tenantId;
	private String app;
	private String permissionCode;
	private List<UUID> userIds = new ArrayList<>();
	private List<String> externalUserIds = new ArrayList<>();
}
