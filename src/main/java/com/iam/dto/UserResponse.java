package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Data
public class UserResponse {
	private UUID id;
	private String username;
	private String displayName;
	private String email;
	private String phone;
	private String status;
	/** HUMAN（真人）或 SYSTEM（非真人系统账号）。新增字段，旧调用方可忽略；缺省按 HUMAN。 */
	private String userType;
	private UUID tenantId;
	private String app;
	private String dataScope;
	private List<String> roles;
	private List<String> permissions;
	/** 是否平台超管（查库，不依赖当前 JWT 上下文角色）。 */
	private boolean platformAdmin;
	/** 当前租户是否具备 tenant.admin（平台超管也视为 true）。 */
	private boolean tenantAdmin;
	/**
	 * 只在 /auth/me 返回：能否使用 IAM 管理台（平台超管，或在任一租户持有 tenant.admin）。
	 * 其他接口为 null；旧前端可忽略，按 platformAdmin || tenantAdmin 判断。
	 */
	private Boolean consoleAccess;
	/** 只在 /auth/me 返回：当前用户能否使用测试用「删除用户」（平台超管且 IAM_USER_HARD_DELETE_ENABLED=true）。 */
	private Boolean userHardDeleteEnabled;
	private List<String> assignedApps;
	private List<AssignedAppResponse> assignedAppDetails;
	private List<UserRoleBindingResponse> roleBindings;
	private long tenantCount;
	/** 所属部门（列表按 tenantId 过滤；详情含所有租户）。新增字段，旧调用方可忽略。 */
	private List<UserOrgUnitResponse> orgUnits;
	/** 已绑定的外部身份：DINGTALK、FXIAOKE。只表示是否绑过，不含 unionId / openUserId。 */
	private List<String> linkedProviders = List.of();
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
