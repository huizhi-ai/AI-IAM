package com.iam.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/** 应用维度的只读授权查询（数据范围成员计算）。结果只含已开通该应用、租户成员身份有效的用户。 */
@Mapper
public interface AppAccessQueryMapper {

	/** 与本人同属任一组织的成员（DEPT）。 */
	List<UUID> findSameOrgUserIds(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId,
			@Param("appId") UUID appId);

	/** 本人所在组织及其全部下级组织的成员（DEPT_AND_CHILDREN）。 */
	List<UUID> findOrgTreeUserIds(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId,
			@Param("appId") UUID appId);

	/** 本人担任负责人的组织及其下级组织的成员（SUBORDINATES）。 */
	List<UUID> findLedOrgTreeUserIds(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId,
			@Param("appId") UUID appId);

	/** 与本人同属任一组织的成员（不要求已开通应用，供委托授权范围判断）。 */
	List<UUID> findSameOrgPeopleIds(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId);

	/** 本人所在组织及其全部下级组织的成员（不要求已开通应用）。 */
	List<UUID> findOrgTreePeopleIds(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId);

	/** 本人担任负责人的组织及其下级组织的成员（不要求已开通应用）。 */
	List<UUID> findLedOrgTreePeopleIds(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId);

}
