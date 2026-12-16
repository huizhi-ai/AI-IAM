package com.iam.service;

import com.iam.config.IamProperties;
import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserExternalId;
import com.iam.dto.UserExternalIdRequest;
import com.iam.dto.UserExternalIdResponse;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserExternalIdMapper;
import com.iam.security.PlatformAdminAuthorization;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** IAM 用户和业务系统本地 id 的映射。允许的 system 由配置决定，默认 {@code app-a}。 */
@Slf4j
@Service
public class UserExternalIdService {

	private static final String INTERNAL_SOURCE = "internal-writeback";

	private final UserExternalIdMapper userExternalIdMapper;
	private final UserAdminService userAdminService;
	private final TenantService tenantService;
	private final PlatformAdminAuthorization authorization;
	private final AdminAuditService adminAuditService;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final PrivilegedAccountGuard privilegedAccountGuard;
	private final Set<String> systems;
	private final Set<String> internalWritableSystems;

	public UserExternalIdService(
			UserExternalIdMapper userExternalIdMapper,
			UserAdminService userAdminService,
			TenantService tenantService,
			PlatformAdminAuthorization authorization,
			AdminAuditService adminAuditService) {
		this(userExternalIdMapper, userAdminService, tenantService, authorization, adminAuditService, null, null);
	}

	public UserExternalIdService(
			UserExternalIdMapper userExternalIdMapper,
			UserAdminService userAdminService,
			TenantService tenantService,
			PlatformAdminAuthorization authorization,
			AdminAuditService adminAuditService,
			TenantMembershipMapper tenantMembershipMapper,
			PrivilegedAccountGuard privilegedAccountGuard) {
		this(userExternalIdMapper, userAdminService, tenantService, authorization, adminAuditService,
				tenantMembershipMapper, privilegedAccountGuard, null);
	}

	@Autowired
	public UserExternalIdService(
			UserExternalIdMapper userExternalIdMapper,
			UserAdminService userAdminService,
			TenantService tenantService,
			PlatformAdminAuthorization authorization,
			AdminAuditService adminAuditService,
			TenantMembershipMapper tenantMembershipMapper,
			PrivilegedAccountGuard privilegedAccountGuard,
			IamProperties iamProperties) {
		this.userExternalIdMapper = userExternalIdMapper;
		this.userAdminService = userAdminService;
		this.tenantService = tenantService;
		this.authorization = authorization;
		this.adminAuditService = adminAuditService;
		this.tenantMembershipMapper = tenantMembershipMapper;
		this.privilegedAccountGuard = privilegedAccountGuard;
		this.systems = iamProperties == null ? Set.of("app-a") : iamProperties.resolveExternalIdSystems();
		Set<String> writable = iamProperties == null
				? Set.of("app-a")
				: iamProperties.resolveExternalIdInternalWritableSystems();
		this.internalWritableSystems = writable;
	}

	public List<UserExternalIdResponse> list(UUID userId) {
		return list(userId, null);
	}

	/** 平台超管可查看全部；租户管理员仅能查看自己有权限且目标用户属于该租户的映射。 */
	public List<UserExternalIdResponse> list(UUID userId, UUID tenantId) {
		requireUser(userId);
		if (tenantId != null && !authorization.isPlatformAdmin()) {
			authorization.requireTenantAccess(tenantId);
			requireTenantMember(tenantId, userId);
			return userExternalIdMapper.findByUserId(userId).stream()
					.filter(row -> tenantId.equals(row.getTenantId()))
					.map(this::toResponse)
					.toList();
		}
		authorization.requirePlatformAdmin();
		return userExternalIdMapper.findByUserId(userId).stream()
				.filter(row -> tenantId == null || tenantId.equals(row.getTenantId()))
				.map(this::toResponse)
				.toList();
	}

	/** 网关内部查询，不走平台管理员鉴权（由 InternalApiAuth 保护）。 */
	public List<UserExternalIdResponse> listInternal(UUID userId) {
		requireUser(userId);
		return userExternalIdMapper.findByUserId(userId).stream().map(this::toResponse).toList();
	}

	public UserExternalIdResponse findInternal(UUID tenantId, String system, String externalId) {
		UserExternalId row = userExternalIdMapper.find(tenantId, system.trim().toLowerCase(), externalId.trim());
		if (row == null) {
			throw BusinessException.notFound("external id not bound");
		}
		return toResponse(row);
	}

	@Transactional
	public UserExternalIdResponse upsert(UUID userId, UserExternalIdRequest request) {
		authorization.requireTenantAccess(request.getTenantId());
		User user = userAdminService.requireUser(userId);
		tenantService.requireTenant(request.getTenantId());
		requireTenantMember(request.getTenantId(), userId);
		if (privilegedAccountGuard != null && user != null) {
			privilegedAccountGuard.checkExternalIdentityBinding(user, "external-id");
			if (authorization.isUserPlatformAdmin(userId)) {
				authorization.requirePlatformAdmin();
			}
		}
		String system = request.getSystem().trim().toLowerCase();
		if (!systems.contains(system)) {
			throw BusinessException.badRequest("system must be one of: " + String.join(", ", systems));
		}
		String externalId = request.getExternalId().trim();
		UserExternalId existing = userExternalIdMapper.findByUser(userId, request.getTenantId(), system);
		if (existing == null) {
			UserExternalId conflict = userExternalIdMapper.find(request.getTenantId(), system, externalId);
			if (conflict != null) {
				throw BusinessException.badRequest("external id already bound");
			}
			UserExternalId row = new UserExternalId();
			row.setUserId(userId);
			row.setTenantId(request.getTenantId());
			row.setSystem(system);
			row.setExternalId(externalId);
			userExternalIdMapper.insert(row);
			UserExternalId created = userExternalIdMapper.findByUser(userId, request.getTenantId(), system);
			adminAuditService.record("user_external_ids", userId, AdminAuditService.CREATE, null,
					externalSnapshot(created));
			return toResponse(created);
		}
		var before = externalSnapshot(existing);
		existing.setExternalId(externalId);
		userExternalIdMapper.updateExternalId(existing);
		UserExternalId updated = userExternalIdMapper.findByUser(userId, request.getTenantId(), system);
		adminAuditService.record("user_external_ids", userId, AdminAuditService.UPDATE, before, externalSnapshot(updated));
		return toResponse(updated);
	}

	/**
	 * 业务系统首次登录建好本地账号后，把自己的用户 id 写回 IAM（由 InternalApiKeyInterceptor 保护）。
	 * 尚无映射时新建；同值重复写回幂等；已有映射且值不同时返回 409，不覆盖。
	 * 该外部 id 已绑定到别的 IAM 用户时拒绝。管理端 {@link #upsert} 仍可手动改映射。
	 */
	@Transactional
	public UserExternalIdResponse upsertInternal(UUID userId, UserExternalIdRequest request) {
		return upsertInternal(userId, request, null);
	}

	@Transactional
	public UserExternalIdResponse upsertInternal(UUID userId, UserExternalIdRequest request, String sourceIp) {
		String system = request.getSystem() == null ? "" : request.getSystem().trim().toLowerCase();
		String externalId = request.getExternalId() == null ? "" : request.getExternalId().trim();
		UUID tenantId = request.getTenantId();
		if (!internalWritableSystems.contains(system)) {
			failInternal(userId, null, tenantId, system, null, externalId, sourceIp,
					"system 不在内部写回白名单");
			throw BusinessException.badRequest("system must be one of: " + String.join(", ", internalWritableSystems));
		}
		if (externalId.isEmpty() || tenantId == null) {
			failInternal(userId, null, tenantId, system, null, externalId, sourceIp, "tenantId 或 externalId 为空");
			throw BusinessException.badRequest("tenantId and externalId are required");
		}
		User user = userAdminService.requireUser(userId);
		String email = user == null ? null : user.getEmail();
		tenantService.requireTenant(tenantId);
		UserExternalId conflict = userExternalIdMapper.find(tenantId, system, externalId);
		if (conflict != null && !userId.equals(conflict.getUserId())) {
			failInternal(userId, email, tenantId, system, null, externalId, sourceIp,
					"该外部 id 已绑定到 IAM 用户 " + conflict.getUserId());
			throw BusinessException.badRequest("external id already bound to another user");
		}
		UserExternalId existing = userExternalIdMapper.findByUser(userId, tenantId, system);
		if (existing != null && externalId.equals(existing.getExternalId())) {
			return toResponse(existing);
		}
		if (existing == null) {
			UserExternalId row = new UserExternalId();
			row.setUserId(userId);
			row.setTenantId(tenantId);
			row.setSystem(system);
			row.setExternalId(externalId);
			userExternalIdMapper.insert(row);
			UserExternalId created = userExternalIdMapper.findByUser(userId, tenantId, system);
			adminAuditService.record("user_external_ids", userId, AdminAuditService.CREATE, null,
					withSource(externalSnapshot(created)));
			log.info("internal external-id writeback created user={} tenant={} system={} externalId={}",
					userId, tenantId, system, externalId);
			return toResponse(created);
		}
		String reason = "已有映射与回写值不一致，未覆盖；如确属业务系统重建用户，请到管理端手动修改映射";
		failInternal(userId, email, tenantId, system, existing.getExternalId(), externalId, sourceIp, reason);
		throw BusinessException.conflict(ErrorCodes.EXTERNAL_ID_MAPPING_CONFLICT, reason);
	}

	private Map<String, Object> withSource(Map<String, Object> snapshot) {
		Map<String, Object> copy = new java.util.LinkedHashMap<>(snapshot);
		copy.put("source", INTERNAL_SOURCE);
		return copy;
	}

	private void failInternal(UUID userId, UUID tenantId, String system, String externalId, String reason) {
		failInternal(userId, null, tenantId, system, null, externalId, null, reason);
	}

	private void failInternal(UUID userId, String email, UUID tenantId, String system,
			String oldExternalId, String requestedExternalId, String sourceIp, String reason) {
		log.warn("internal external-id writeback failed user={} email={} tenant={} system={} from={} to={} sourceIp={} reason={}",
				userId, email, tenantId, system, oldExternalId, requestedExternalId, sourceIp, reason);
	}

	@Transactional
	public void delete(UUID userId, UUID tenantId, String system) {
		authorization.requireTenantAccess(tenantId);
		requireTenantMember(tenantId, userId);
		if (privilegedAccountGuard != null && authorization.isUserPlatformAdmin(userId)) {
			authorization.requirePlatformAdmin();
		}
		String normalized = system.trim().toLowerCase();
		UserExternalId existing = userExternalIdMapper.findByUser(userId, tenantId, normalized);
		if (existing != null) {
			adminAuditService.record("user_external_ids", userId, AdminAuditService.DELETE,
					externalSnapshot(existing), null);
		}
		userExternalIdMapper.delete(userId, tenantId, normalized);
	}

	private void requireTenantMember(UUID tenantId, UUID userId) {
		if (tenantMembershipMapper == null) {
			return;
		}
		TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId);
		if (membership == null) {
			throw BusinessException.forbidden("User is not a member of this tenant");
		}
	}

	private void requireUser(UUID userId) {
		userAdminService.requireUser(userId);
	}

	private Map<String, Object> externalSnapshot(UserExternalId row) {
		return AdminAuditService.snapshot(
				"userId", row.getUserId(),
				"tenantId", row.getTenantId(),
				"system", row.getSystem(),
				"externalId", row.getExternalId());
	}

	private UserExternalIdResponse toResponse(UserExternalId row) {
		UserExternalIdResponse response = new UserExternalIdResponse();
		response.setUserId(row.getUserId());
		response.setTenantId(row.getTenantId());
		response.setSystem(row.getSystem());
		response.setExternalId(row.getExternalId());
		response.setCreatedAt(row.getCreatedAt());
		response.setUpdatedAt(row.getUpdatedAt());
		return response;
	}
}
