package com.iam.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.List;
import java.util.UUID;

/**
 * 按数据范围算出的可见成员。{@code allUsers=true}（TENANT）时调用方不加过滤，{@code userIds} 与 {@code externalUserIds} 都为空。
 * 其余档位 {@code userIds} 恒含本人，且只含已开通该应用的租户在职成员。
 * {@code externalUserIds} 是这些 IAM 用户在该应用里的外部账号 id（来自 {@code user_external_ids}，system 为应用编码）；
 * 还没有该应用外部 ID 映射的人不会出现在该列表里。
 * <p>带 {@code module} 查询参数时按该模块的数据范围计算（{@code dataScope} 为实际使用的范围；
 * 用户在该模块没有任何权限时按 SELF 只返回本人，{@code moduleDataScope} 为 null）。不带时与原来完全一致。
 */
@Data
public class AppVisibleUsersResponse {
	private UUID userId;
	private UUID tenantId;
	private String app;
	private String dataScope;
	/** 请求的模块；未指定时为 null。 */
	private String module;
	/** 该模块的数据范围；未指定模块或用户在该模块没有权限时为 null。 */
	private String moduleDataScope;
	private boolean allUsers;
	private List<UUID> userIds;
	private List<String> externalUserIds;
	/** 可见用户直属且完全启用（自身及祖先均为 ACTIVE）的部门 id，已去重；
	 * {@code allUsers=true} 或没有符合条件的部门时为空列表。 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	private List<UUID> orgUnitIds = List.of();
}
