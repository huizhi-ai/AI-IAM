package com.iam.mapper;

import com.iam.domain.OrgUnit;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface OrgUnitMapper {

	OrgUnit findById(@Param("id") UUID id);

	OrgUnit findByTenantIdAndCode(@Param("tenantId") UUID tenantId, @Param("code") String code);

	List<OrgUnit> findByTenantId(@Param("tenantId") UUID tenantId);

	/** ding_dept_id 全局唯一（跨租户）。 */
	OrgUnit findByDingDeptId(@Param("dingDeptId") Long dingDeptId);

	/** 严格下级（不含自己）：path 以 {@code path + "/"} 开头。编码里的 % _ \ 已转义，不会误匹配。 */
	default List<OrgUnit> findDescendants(UUID tenantId, String path) {
		return findByPathLike(tenantId, descendantPathPattern(path));
	}

	/** 把 oldPath 下所有严格下级的路径前缀换成 newPath，depth 统一加 depthDelta；返回改动行数。 */
	default int rebaseDescendants(UUID tenantId, String oldPath, String newPath, int depthDelta) {
		return rebasePathPrefix(tenantId, descendantPathPattern(oldPath), oldPath, newPath, depthDelta);
	}

	List<OrgUnit> findByPathLike(@Param("tenantId") UUID tenantId, @Param("pathPattern") String pathPattern);

	int rebasePathPrefix(@Param("tenantId") UUID tenantId, @Param("pathPattern") String pathPattern,
			@Param("oldPath") String oldPath, @Param("newPath") String newPath, @Param("depthDelta") int depthDelta);

	int insert(OrgUnit orgUnit);

	int update(OrgUnit orgUnit);

	/** 仅钉钉同步使用：写入 org_units.ding_dept_id。 */
	int updateDingDeptId(@Param("id") UUID id, @Param("dingDeptId") Long dingDeptId);

	int updateLeaderUserId(@Param("id") UUID id, @Param("leaderUserId") UUID leaderUserId);

	int updateStatus(@Param("id") UUID id, @Param("status") String status);

	/** LIKE 模式（ESCAPE '\'）：转义 path 里的 \ % _，再接 "/%" 只匹配严格下级。 */
	static String descendantPathPattern(String path) {
		String escaped = path.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
		return escaped + "/%";
	}
}
