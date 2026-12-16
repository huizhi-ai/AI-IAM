package com.iam.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.UUID;

/**
 * 测试用「物理删除用户」专用 SQL（见 {@code UserHardDeleteService}）。每条语句只按 user_id 动一张表，
 * 返回影响行数供日志与审计。审计表（admin_audit_logs / audit_events）只把 user_id 置空，不删行。
 * 只删除 IAM 库里的用户记录，不碰其他业务库。
 */
@Mapper
public interface UserHardDeleteMapper {

	int deleteUserRoles(@Param("userId") UUID userId);

	int deleteUserAppAssignments(@Param("userId") UUID userId);

	int deleteUserOrgMemberships(@Param("userId") UUID userId);

	int deleteTenantMemberships(@Param("userId") UUID userId);

	int deleteCredentials(@Param("userId") UUID userId);

	int deleteFederatedIdentities(@Param("userId") UUID userId);

	int deleteUserExternalIds(@Param("userId") UUID userId);

	int deleteRefreshTokens(@Param("userId") UUID userId);

	int deleteAuthorizationCodes(@Param("userId") UUID userId);

	int deleteAgentApiKeysOwnedBy(@Param("userId") UUID userId);

	int clearAgentApiKeysCreatedBy(@Param("userId") UUID userId);

	int clearAgentsUserRefs(@Param("userId") UUID userId);

	int clearOrgUnitLeader(@Param("userId") UUID userId);

	int clearDingTalkImportMemberUser(@Param("userId") UUID userId);

	int deleteEmailVerificationCodes(@Param("email") String email);

	int clearAdminAuditLogActor(@Param("userId") UUID userId);

	int clearAuditEventActor(@Param("userId") UUID userId);

	int deleteUser(@Param("userId") UUID userId);
}
