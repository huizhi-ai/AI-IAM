package com.iam.mapper;

import com.iam.domain.DingTalkMirrorDept;
import com.iam.domain.DingTalkMirrorMembership;
import com.iam.domain.DingTalkMirrorUser;
import com.iam.domain.DingTalkOrgImportBatch;
import com.iam.domain.DingTalkOrgImportMember;
import com.iam.domain.DingTalkOrgImportPendingChange;
import com.iam.domain.DingTalkOrgImportUnit;
import com.iam.domain.IdentitySubjectLink;
import com.iam.domain.OrgUnit;
import com.iam.domain.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** 管理台「钉钉导入组织架构」：读钉钉镜像表（不调钉钉接口）+ 读写导入相关的新表。 */
@Mapper
public interface DingTalkOrgImportMapper {

	// ---------- 钉钉镜像（只读） ----------

	List<DingTalkMirrorDept> findMirrorDepts(@Param("includeDisabled") boolean includeDisabled);

	DingTalkMirrorDept findMirrorDept(@Param("dingDeptId") Long dingDeptId);

	List<DingTalkMirrorUser> findMirrorUsers(@Param("dingUserids") Collection<String> dingUserids);

	/** 在职（镜像 ACTIVE）员工的部门关系；dingDeptIds 为空 = 全部。 */
	List<DingTalkMirrorMembership> findMirrorMemberships(@Param("dingDeptIds") Collection<Long> dingDeptIds);

	// ---------- IAM 用户批量匹配（只读） ----------

	List<IdentitySubjectLink> findIdentityLinks(@Param("provider") String provider,
			@Param("subjects") Collection<String> subjects);

	List<User> findUsersByEmails(@Param("emails") Collection<String> normalizedEmails);

	List<User> findUsersByIds(@Param("ids") Collection<UUID> ids);

	/** 这些用户里，哪些是该租户的 ACTIVE 成员。 */
	List<UUID> findActiveTenantMemberIds(@Param("tenantId") UUID tenantId, @Param("userIds") Collection<UUID> userIds);

	// ---------- 导入部门 ----------

	int insertUnit(DingTalkOrgImportUnit unit);

	DingTalkOrgImportUnit findUnit(@Param("orgUnitId") UUID orgUnitId);

	DingTalkOrgImportUnit findUnitByDingDept(@Param("tenantId") UUID tenantId, @Param("dingDeptId") Long dingDeptId);

	List<DingTalkOrgImportUnit> findUnits(@Param("tenantId") UUID tenantId);

	List<UUID> findProtectedUnitIds(@Param("tenantId") UUID tenantId);

	int updateUnitBaseline(@Param("orgUnitId") UUID orgUnitId, @Param("dingName") String dingName,
			@Param("dingParentDeptId") Long dingParentDeptId, @Param("dingStatus") String dingStatus);

	/** protected=false 表示停止跟踪（不再检测变更、正式映射也不再保护）；重新导入时恢复为 true。 */
	int updateUnitTracking(@Param("orgUnitId") UUID orgUnitId, @Param("protectedUnit") boolean protectedUnit,
			@Param("dingName") String dingName, @Param("dingParentDeptId") Long dingParentDeptId,
			@Param("dingStatus") String dingStatus);

	/** 组织树批量用：所有已写 ding_dept_id 的 IAM 部门（id / tenant / code / name / status / ding_dept_id）。 */
	List<OrgUnit> findOrgUnitsWithDingDeptId();

	// ---------- 成员基线 ----------

	List<DingTalkOrgImportMember> findMembers(@Param("orgUnitId") UUID orgUnitId);

	int upsertMember(DingTalkOrgImportMember member);

	/** 已有基线行时不改（重复导入不会把已导入的人降级为未导入）。 */
	int insertMemberIfAbsent(DingTalkOrgImportMember member);

	int deleteMember(@Param("orgUnitId") UUID orgUnitId, @Param("dingUserid") String dingUserid);

	// ---------- 导入批次 ----------

	int insertBatch(DingTalkOrgImportBatch batch);

	int updateBatch(DingTalkOrgImportBatch batch);

	DingTalkOrgImportBatch findBatch(@Param("id") UUID id);

	List<DingTalkOrgImportBatch> findBatches(@Param("tenantId") UUID tenantId, @Param("offset") int offset,
			@Param("limit") int limit);

	long countBatches(@Param("tenantId") UUID tenantId);

	// ---------- 待确认变更 ----------

	/** 同一部门同一类型同一对象已有 PENDING 时不重复插入；返回 1 = 新插入。 */
	int insertPendingChangeIfAbsent(DingTalkOrgImportPendingChange change);

	List<DingTalkOrgImportPendingChange> findPendingChanges(@Param("tenantId") UUID tenantId,
			@Param("status") String status, @Param("offset") int offset, @Param("limit") int limit);

	long countPendingChanges(@Param("tenantId") UUID tenantId, @Param("status") String status);

	DingTalkOrgImportPendingChange findPendingChange(@Param("id") UUID id);

	List<DingTalkOrgImportPendingChange> findOpenChangesForUnit(@Param("orgUnitId") UUID orgUnitId);

	int resolvePendingChange(@Param("id") UUID id, @Param("status") String status,
			@Param("resolvedBy") UUID resolvedBy, @Param("resolvedAt") OffsetDateTime resolvedAt,
			@Param("note") String note);
}
