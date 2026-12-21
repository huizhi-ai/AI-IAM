package com.iam.mapper;

import com.iam.common.AmbiguousEmailException;
import com.iam.common.EmailNormalizer;
import com.iam.domain.User;
import com.iam.dto.InternalOrgUserItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.UUID;

@Mapper
public interface UserMapper {

	User findById(@Param("id") UUID id);

	List<User> findByIds(@Param("ids") List<UUID> ids);

	User findByUsername(@Param("username") String username);

	/**
	 * 按邮箱忽略大小写查唯一用户：入参先经 {@link EmailNormalizer} 规范化，再按 {@code LOWER(email)} 比较。
	 * 空邮箱返回 null；uk_users_email 区分大小写，历史数据里可能有仅大小写不同的多行，
	 * 命中多于一行时绝不任选一个，记 warn 并抛 {@link AmbiguousEmailException}（调用方补充步骤上下文）。
	 */
	default User findByEmail(String email) {
		String normalized = EmailNormalizer.normalize(email);
		if (normalized == null) {
			return null;
		}
		List<User> matches = findAllByEmailIgnoreCase(normalized);
		if (matches == null || matches.isEmpty()) {
			return null;
		}
		if (matches.size() > 1) {
			AmbiguousEmailException ex = new AmbiguousEmailException(normalized, matches);
			LoggerFactory.getLogger(UserMapper.class).warn(
					"users.email lookup is ambiguous: email {} (input {}) matches {} IAM users case-insensitively: {}; "
							+ "refusing to pick one (fix the duplicate emails manually)",
					normalized, email, matches.size(), ex.describeMatches());
			throw ex;
		}
		return matches.get(0);
	}

	/**
	 * LOWER(email) = 已规范化（{@link EmailNormalizer}：trim + 小写）的邮箱；uk_users_email 区分大小写，所以可能多于一行，
	 * 按 created_at, id 排序。入参必须已规范化。
	 */
	List<User> findAllByEmailIgnoreCase(@Param("email") String normalizedEmail);

	List<User> findAll(@Param("tenantId") UUID tenantId);

	/** 旧签名保留：不带部门筛选。 */
	default List<User> search(UUID tenantId, String keyword, int offset, int limit) {
		return searchFiltered(tenantId, keyword, null, null, offset, limit);
	}

	default long count(UUID tenantId, String keyword) {
		return countFiltered(tenantId, keyword, null, null);
	}

	/**
	 * 分页搜索；orgUnitId 非空时只要该部门成员（需同时给 tenantId），
	 * orgPathPattern 非空时连同路径匹配该模式的下级部门成员（模式由 OrgUnitMapper.descendantPathPattern 生成）。
	 */
	List<User> searchFiltered(@Param("tenantId") UUID tenantId,
			@Param("keyword") String keyword,
			@Param("orgUnitId") UUID orgUnitId,
			@Param("orgPathPattern") String orgPathPattern,
			@Param("offset") int offset,
			@Param("limit") int limit);

	long countFiltered(@Param("tenantId") UUID tenantId,
			@Param("keyword") String keyword,
			@Param("orgUnitId") UUID orgUnitId,
			@Param("orgPathPattern") String orgPathPattern);

	/**
	 * 内部接口：在指定部门集合中查找启用用户（users.status 与该租户 tenant_memberships.status 均为 ACTIVE）。
	 * 多部门归属通过 {@code u.id IN (...)} 去重，按 created_at, id 稳定排序。
	 */
	List<InternalOrgUserItem> searchActiveUsersByOrgUnits(@Param("tenantId") UUID tenantId,
			@Param("orgUnitIds") List<UUID> orgUnitIds,
			@Param("offset") int offset,
			@Param("limit") int limit);

	long countActiveIdsByOrgUnits(@Param("tenantId") UUID tenantId,
			@Param("orgUnitIds") List<UUID> orgUnitIds);

	int insert(User user);

	int update(User user);

	int updateStatus(@Param("id") UUID id, @Param("status") String status);

	/** 只供启动引导把系统账号标成 SYSTEM；管理接口不调用，账号类型不能经 API 修改。 */
	int updateUserType(@Param("id") UUID id, @Param("userType") String userType);

	/**
	 * 仅当 users.phone 为空（NULL 或全空白）时写入手机号，绝不覆盖已有值（条件写在 WHERE 里，并发下也不会覆盖）。
	 * @return 更新行数：1 = 已写入；0 = 用户已有手机号或用户不存在
	 */
	int fillPhoneIfBlank(@Param("id") UUID id, @Param("phone") String phone);
}
