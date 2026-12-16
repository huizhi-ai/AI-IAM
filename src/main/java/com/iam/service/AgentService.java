package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.Agent;
import com.iam.domain.AgentApiKey;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserExternalId;
import com.iam.dto.AgentRequest;
import com.iam.dto.AgentResponse;
import com.iam.mapper.AgentApiKeyMapper;
import com.iam.mapper.AgentMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserExternalIdMapper;
import com.iam.mapper.UserMapper;
import com.iam.security.AuthContext;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.PrincipalLiveCache;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 一等公民 AI Agent 主体管理服务。 */
@Service
@RequiredArgsConstructor
public class AgentService {

	private static final Set<String> MODES = Set.of("ON_BEHALF_OF", "AUTONOMOUS");
	private static final Set<String> AUDIENCES = Set.of("ai", "mcp");

	private final AgentMapper agentMapper;
	private final AgentApiKeyMapper agentApiKeyMapper;
	private final TenantService tenantService;
	private final UserMapper userMapper;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final UserExternalIdMapper userExternalIdMapper;
	private final PlatformAdminAuthorization authorization;
	private final PrincipalLiveCache principalLiveCache;
	private final AuditService auditService;
	private final AdminAuditService adminAuditService;

	public List<AgentResponse> list(UUID tenantId) {
		authorization.requireTenantAccess(tenantId);
		tenantService.requireTenant(tenantId);
		List<Agent> agents = agentMapper.findByTenantId(tenantId);
		List<AgentApiKey> keys = agentApiKeyMapper.findByTenantId(tenantId);
		return agents.stream().map(a -> toResponse(a, tenantId, keys)).toList();
	}

	@Transactional
	public AgentResponse create(UUID tenantId, AgentRequest request) {
		authorization.requireTenantAccess(tenantId);
		tenantService.requireTenant(tenantId);
		String code = normalizeCode(request.getCode());
		if (agentMapper.findByTenantIdAndCode(tenantId, code) != null) {
			throw BusinessException.conflict("Agent code already exists in this tenant: " + code);
		}
		UUID ownerId = request.getOwnerUserId() != null ? request.getOwnerUserId() : AuthContext.getUserId();
		if (ownerId != null) {
			requireActiveMember(tenantId, ownerId, "ownerUserId");
		}
		String mode = normalizeMode(request.getDelegationMode());
		UUID actingUserId = resolveAndValidateActingUser(tenantId, mode, request.getActingUserId());
		List<String> audiences = normalizeAudiences(request.getAllowedAudiences());
		List<String> maxScopes = normalizeScopes(request.getMaxScopes());

		Agent row = new Agent();
		row.setId(UUID.randomUUID());
		row.setTenantId(tenantId);
		row.setCode(code);
		row.setName(request.getName().trim());
		row.setDescription(StringUtils.hasText(request.getDescription()) ? request.getDescription().trim() : null);
		row.setOwnerUserId(ownerId);
		row.setDelegationMode(mode);
		row.setActingUserId(actingUserId);
		row.setAllowedAudiences(String.join(",", audiences));
		row.setMaxScopes(maxScopes.isEmpty() ? null : String.join(" ", maxScopes));
		row.setStatus("ACTIVE");
		row.setCreatedBy(AuthContext.getUserId());
		agentMapper.insert(row);

		Agent created = agentMapper.findById(row.getId());
		adminAuditService.record("agents", created.getId(), AdminAuditService.CREATE, null, snapshot(created));
		auditService.record(AuditService.AGENT_CREATED, tenantId, AuthContext.getUserId(), true,
				"{\"agentId\":\"" + created.getId() + "\",\"code\":\"" + created.getCode() + "\"}");
		return toResponse(created, tenantId, List.of());
	}

	@Transactional
	public AgentResponse update(UUID tenantId, UUID id, AgentRequest request) {
		authorization.requireTenantAccess(tenantId);
		Agent existing = requireAgent(tenantId, id);
		Map<String, Object> before = snapshot(existing);

		UUID ownerId = request.getOwnerUserId() != null ? request.getOwnerUserId() : existing.getOwnerUserId();
		if (ownerId != null) {
			requireActiveMember(tenantId, ownerId, "ownerUserId");
		}
		String mode = StringUtils.hasText(request.getDelegationMode())
				? normalizeMode(request.getDelegationMode())
				: existing.getDelegationMode();
		UUID actingUserId = resolveAndValidateActingUser(tenantId, mode, request.getActingUserId());
		List<String> audiences = normalizeAudiences(request.getAllowedAudiences());
		List<String> maxScopes = normalizeScopes(request.getMaxScopes());

		existing.setName(request.getName().trim());
		existing.setDescription(StringUtils.hasText(request.getDescription()) ? request.getDescription().trim() : null);
		existing.setOwnerUserId(ownerId);
		existing.setDelegationMode(mode);
		existing.setActingUserId(actingUserId);
		existing.setAllowedAudiences(String.join(",", audiences));
		existing.setMaxScopes(maxScopes.isEmpty() ? null : String.join(" ", maxScopes));
		agentMapper.update(existing);

		Agent updated = agentMapper.findById(id);
		principalLiveCache.invalidateAgent(id);
		adminAuditService.record("agents", id, AdminAuditService.UPDATE, before, snapshot(updated));
		auditService.record(AuditService.AGENT_UPDATED, tenantId, AuthContext.getUserId(), true,
				"{\"agentId\":\"" + id + "\"}");
		return toResponse(updated, tenantId, agentApiKeyMapper.findByAgentId(id));
	}

	@Transactional
	public AgentResponse updateStatus(UUID tenantId, UUID id, String status) {
		authorization.requireTenantAccess(tenantId);
		Agent existing = requireAgent(tenantId, id);
		String normalized = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
		if (!"ACTIVE".equals(normalized) && !"DISABLED".equals(normalized)) {
			throw BusinessException.badRequest("status must be ACTIVE or DISABLED");
		}
		Map<String, Object> before = snapshot(existing);
		agentMapper.updateStatus(id, normalized);
		if ("DISABLED".equals(normalized)) {
			agentApiKeyMapper.revokeByAgentId(id, OffsetDateTime.now());
		}
		principalLiveCache.invalidateAgent(id);
		Agent updated = agentMapper.findById(id);
		adminAuditService.record("agents", id, AdminAuditService.UPDATE, before, snapshot(updated));
		auditService.record(AuditService.AGENT_STATUS_CHANGED, tenantId, AuthContext.getUserId(), true,
				"{\"agentId\":\"" + id + "\",\"status\":\"" + normalized + "\"}");
		return toResponse(updated, tenantId, agentApiKeyMapper.findByAgentId(id));
	}

	@Transactional
	public void delete(UUID tenantId, UUID id) {
		authorization.requireTenantAccess(tenantId);
		Agent existing = requireAgent(tenantId, id);
		List<AgentApiKey> keys = agentApiKeyMapper.findByAgentId(id);
		boolean hasActive = keys != null && keys.stream()
				.anyMatch(k -> Boolean.TRUE.equals(k.getEnabled()) && k.getRevokedAt() == null);
		if (hasActive) {
			throw BusinessException.badRequest("该智能体下仍有未吊销密钥，请先停用或吊销所有关联密钥");
		}
		if (keys != null && !keys.isEmpty()) {
			throw BusinessException.badRequest("该智能体已有历史签发密钥记录，请使用停用而非物理删除");
		}
		agentMapper.deleteById(id);
		principalLiveCache.invalidateAgent(id);
		adminAuditService.record("agents", id, AdminAuditService.DELETE, snapshot(existing), null);
		auditService.record(AuditService.AGENT_DELETED, tenantId, AuthContext.getUserId(), true,
				"{\"agentId\":\"" + id + "\"}");
	}

	private Agent requireAgent(UUID tenantId, UUID id) {
		Agent agent = agentMapper.findById(id);
		if (agent == null || !tenantId.equals(agent.getTenantId())) {
			throw BusinessException.notFound("Agent not found");
		}
		return agent;
	}

	private UUID resolveAndValidateActingUser(UUID tenantId, String mode, UUID requestedActingUserId) {
		if ("AUTONOMOUS".equals(mode)) {
			return null;
		}
		if (requestedActingUserId == null) {
			throw BusinessException.badRequest("ON_BEHALF_OF 模式必须指定默认代办员工");
		}
		requireActiveMember(tenantId, requestedActingUserId, "actingUserId");
		return requestedActingUserId;
	}

	private void requireActiveMember(UUID tenantId, UUID userId, String field) {
		User user = userMapper.findById(userId);
		if (user == null || !"ACTIVE".equals(user.getStatus())) {
			throw BusinessException.badRequest(field + " is not an active user");
		}
		TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId);
		if (membership == null || !"ACTIVE".equals(membership.getStatus())) {
			throw BusinessException.badRequest(field + " is not an active member of this tenant");
		}
	}

	private AgentResponse toResponse(Agent row, UUID tenantId, List<AgentApiKey> keys) {
		AgentResponse resp = new AgentResponse();
		resp.setId(row.getId());
		resp.setTenantId(row.getTenantId());
		resp.setCode(row.getCode());
		resp.setName(row.getName());
		resp.setDescription(row.getDescription());
		resp.setOwnerUserId(row.getOwnerUserId());
		resp.setOwnerDisplayName(resolveUserLabel(row.getOwnerUserId()));
		resp.setDelegationMode(row.getDelegationMode());
		resp.setActingUserId(row.getActingUserId());
		resp.setActingUserDisplayName(resolveUserLabel(row.getActingUserId()));
		if (row.getActingUserId() != null && userExternalIdMapper != null) {
			List<String> systems = userExternalIdMapper.findByUserId(row.getActingUserId()).stream()
					.filter(ext -> tenantId.equals(ext.getTenantId()))
					.map(UserExternalId::getSystem)
					.distinct()
					.sorted()
					.toList();
			resp.setActingUserExternalSystems(systems);
		}
		else {
			resp.setActingUserExternalSystems(List.of());
		}
		resp.setAllowedAudiences(parseCommaList(row.getAllowedAudiences()));
		resp.setMaxScopes(parseSpaceList(row.getMaxScopes()));
		resp.setStatus(row.getStatus());
		int activeCount = keys == null ? 0 : (int) keys.stream()
				.filter(k -> row.getId().equals(k.getAgentId())
						&& Boolean.TRUE.equals(k.getEnabled())
						&& k.getRevokedAt() == null)
				.count();
		resp.setActiveKeyCount(activeCount);
		resp.setCreatedAt(row.getCreatedAt());
		resp.setUpdatedAt(row.getUpdatedAt());
		return resp;
	}

	private String resolveUserLabel(UUID userId) {
		if (userId == null) {
			return null;
		}
		User user = userMapper.findById(userId);
		if (user == null) {
			return null;
		}
		if (StringUtils.hasText(user.getDisplayName())) {
			return user.getDisplayName();
		}
		if (StringUtils.hasText(user.getUsername())) {
			return user.getUsername();
		}
		return user.getEmail();
	}

	private static String normalizeCode(String raw) {
		if (!StringUtils.hasText(raw)) {
			throw BusinessException.badRequest("Agent code is required");
		}
		String code = raw.trim().toLowerCase(Locale.ROOT);
		if (!code.matches("^[a-z0-9][a-z0-9._-]{1,62}$")) {
			throw BusinessException.badRequest("Agent code must match [a-z0-9][a-z0-9._-]{1,62}");
		}
		return code;
	}

	private static String normalizeMode(String raw) {
		if (!StringUtils.hasText(raw)) {
			return "ON_BEHALF_OF";
		}
		String mode = raw.trim().toUpperCase(Locale.ROOT);
		if (!MODES.contains(mode)) {
			throw BusinessException.badRequest("delegationMode must be ON_BEHALF_OF or AUTONOMOUS");
		}
		return mode;
	}

	private static List<String> normalizeAudiences(List<String> input) {
		if (input == null || input.isEmpty()) {
			return List.of("ai", "mcp");
		}
		Set<String> set = new LinkedHashSet<>();
		for (String raw : input) {
			if (!StringUtils.hasText(raw)) {
				continue;
			}
			String aud = raw.trim().toLowerCase(Locale.ROOT);
			if (!AUDIENCES.contains(aud)) {
				throw BusinessException.badRequest("allowedAudiences only supports ai or mcp");
			}
			set.add(aud);
		}
		return set.isEmpty() ? List.of("ai", "mcp") : List.copyOf(set);
	}

	private static List<String> normalizeScopes(List<String> input) {
		if (input == null || input.isEmpty()) {
			return List.of();
		}
		Set<String> set = new LinkedHashSet<>();
		for (String raw : input) {
			if (StringUtils.hasText(raw)) {
				set.add(raw.trim());
			}
		}
		return List.copyOf(set);
	}

	private static List<String> parseCommaList(String raw) {
		if (!StringUtils.hasText(raw)) {
			return List.of();
		}
		return Arrays.stream(raw.split(",")).map(String::trim).filter(StringUtils::hasText).toList();
	}

	private static List<String> parseSpaceList(String raw) {
		if (!StringUtils.hasText(raw)) {
			return List.of();
		}
		return Arrays.stream(raw.trim().split("\\s+")).filter(StringUtils::hasText).toList();
	}

	private static Map<String, Object> snapshot(Agent a) {
		return AdminAuditService.snapshot(
				"id", a.getId(),
				"tenantId", a.getTenantId(),
				"code", a.getCode(),
				"name", a.getName(),
				"ownerUserId", a.getOwnerUserId(),
				"delegationMode", a.getDelegationMode(),
				"actingUserId", a.getActingUserId(),
				"allowedAudiences", a.getAllowedAudiences(),
				"maxScopes", a.getMaxScopes(),
				"status", a.getStatus());
	}
}
