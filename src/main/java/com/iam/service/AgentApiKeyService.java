package com.iam.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.iam.common.BusinessException;
import com.iam.common.TokenHashes;
import com.iam.domain.Agent;
import com.iam.domain.AgentApiKey;
import com.iam.domain.App;
import com.iam.domain.Permission;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.dto.AgentApiKeyCreateRequest;
import com.iam.dto.AgentApiKeyResponse;
import com.iam.dto.GatewayScopeItem;
import com.iam.dto.TokenIntrospectResponse;
import com.iam.mapper.AgentApiKeyMapper;
import com.iam.mapper.AgentMapper;
import com.iam.mapper.AppMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserMapper;
import com.iam.security.AuthContext;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.PrincipalLiveCache;
import com.iam.security.PrivilegedScopes;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 分租户 sk_live_ 密钥；明文只在创建时返回。audience 只接受 ai 或 mcp。 */
@Service
@RequiredArgsConstructor
public class AgentApiKeyService {

	public static final String PREFIX = "sk_live_";
	public static final int MAX_ACTIVE_KEYS_PER_TENANT = 50;
	private static final int PREFIX_DISPLAY_LEN = 16;
	private static final Map<String, List<String>> DEFAULT_AUDIENCE_SCOPES = Map.of(
			"ai", List.of("ai.chat", "ai.workflow.invoke"),
			"mcp", List.of("agent.demo.read", "agent.demo.propose"));

	private final AgentApiKeyMapper agentApiKeyMapper;
	private final TenantMapper tenantMapper;
	private final UserMapper userMapper;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final AppMapper appMapper;
	private final UserAppAssignmentMapper userAppAssignmentMapper;
	private final TenantService tenantService;
	private final PlatformAdminAuthorization authorization;
	private final AuditService auditService;
	private final PrincipalLiveCache principalLiveCache;
	private final SecureRandom secureRandom = new SecureRandom();
	/** 同一把 Key 5 分钟最多写一次 last_used，避免验票路径打行锁。 */
	private final Cache<UUID, Boolean> lastUsedGate = Caffeine.newBuilder()
			.expireAfterWrite(Duration.ofMinutes(5))
			.maximumSize(20_000)
			.build();

	@Autowired(required = false)
	private PermissionMapper permissionMapper;
	@Autowired(required = false)
	private AgentMapper agentMapper;
	@Autowired(required = false)
	private AdminAuditService adminAuditService;

	public List<AgentApiKeyResponse> list(UUID tenantId) {
		authorization.requireTenantAccess(tenantId);
		tenantService.requireTenant(tenantId);
		Map<UUID, Agent> agentsById = loadAgentsMap(tenantId);
		List<AgentApiKey> rows = agentApiKeyMapper.findByTenantId(tenantId);
		Map<UUID, String> labels = loadUserLabels(rows);
		return rows.stream()
				.map(row -> toResponse(
						row,
						null,
						row.getAgentId() == null ? null : agentsById.get(row.getAgentId()),
						row.getUserId() == null ? null : labels.get(row.getUserId())))
				.toList();
	}

	/** 动态网关权限目录：基于 permissions 元数据 + 租户/用户/智能体资格实时计算。 */
	public List<GatewayScopeItem> listScopeCatalog(UUID tenantId, String audience, UUID userId, UUID agentId) {
		authorization.requireTenantAccess(tenantId);
		tenantService.requireTenant(tenantId);
		String normalizedAud = StringUtils.hasText(audience) ? audience.trim().toLowerCase(Locale.ROOT) : null;
		if (normalizedAud != null && !DEFAULT_AUDIENCE_SCOPES.containsKey(normalizedAud)) {
			throw BusinessException.badRequest("audience must be ai or mcp");
		}
		Agent agent = null;
		UUID effectiveUserId = userId;
		if (agentId != null && agentMapper != null) {
			agent = agentMapper.findById(agentId);
			if (agent == null || !tenantId.equals(agent.getTenantId())) {
				throw BusinessException.notFound("Agent not found");
			}
			if (effectiveUserId == null && "ON_BEHALF_OF".equals(agent.getDelegationMode())) {
				effectiveUserId = agent.getActingUserId();
			}
		}
		List<Permission> catalog = loadScopePermissions(normalizedAud);
		Set<String> agentMaxScopes = agent != null && StringUtils.hasText(agent.getMaxScopes())
				? new LinkedHashSet<>(parseScopes(agent.getMaxScopes()))
				: null;
		List<String> agentAudiences = agent != null && StringUtils.hasText(agent.getAllowedAudiences())
				? Arrays.stream(agent.getAllowedAudiences().split(",")).map(String::trim).toList()
				: null;

		List<GatewayScopeItem> result = new ArrayList<>();
		for (Permission p : catalog) {
			GatewayScopeItem item = new GatewayScopeItem();
			item.setCode(p.getCode());
			item.setName(p.getName());
			item.setDescription(p.getDescription());
			item.setAudience(p.getGatewayAudience());
			item.setAppCode(p.getAppCode());
			item.setRiskLevel(StringUtils.hasText(p.getRiskLevel()) ? p.getRiskLevel() : defaultRiskLevel(p.getCode()));
			item.setPrivilegedMachineOnly(Boolean.TRUE.equals(p.getPrivilegedMachineOnly()));

			String reason = evaluateEntitlementReason(tenantId, effectiveUserId, p, agentMaxScopes, agentAudiences);
			item.setEntitled(reason == null);
			item.setReason(reason);
			result.add(item);
		}
		return result;
	}

	@Transactional
	public AgentApiKeyResponse create(UUID tenantId, AgentApiKeyCreateRequest request) {
		authorization.requireTenantAccess(tenantId);
		tenantService.requireTenant(tenantId);
		if (agentApiKeyMapper.countActiveByTenantId(tenantId) >= MAX_ACTIVE_KEYS_PER_TENANT) {
			throw BusinessException.badRequest("Too many agent API keys for this tenant");
		}
		String audience = request.getAudience().trim().toLowerCase(Locale.ROOT);
		if (!DEFAULT_AUDIENCE_SCOPES.containsKey(audience)) {
			throw BusinessException.badRequest("audience must be ai or mcp");
		}

		Agent agent = null;
		UUID userId = request.getUserId();
		if (request.getAgentId() != null) {
			if (agentMapper == null) {
				throw BusinessException.badRequest("Agent registry unavailable");
			}
			agent = agentMapper.findById(request.getAgentId());
			if (agent == null || !tenantId.equals(agent.getTenantId())) {
				throw BusinessException.notFound("Agent not found");
			}
			if (!"ACTIVE".equals(agent.getStatus())) {
				throw BusinessException.badRequest("Agent is disabled");
			}
			if (StringUtils.hasText(agent.getAllowedAudiences())) {
				List<String> allowed = Arrays.stream(agent.getAllowedAudiences().split(","))
						.map(String::trim)
						.map(s -> s.toLowerCase(Locale.ROOT))
						.toList();
				if (!allowed.contains(audience)) {
					throw BusinessException.forbidden("Agent does not allow audience: " + audience);
				}
			}
			if (userId == null && "ON_BEHALF_OF".equals(agent.getDelegationMode())) {
				userId = agent.getActingUserId();
			}
		}

		if (userId != null) {
			requireActiveMember(tenantId, userId);
		}

		List<Permission> catalogPermissions = loadScopePermissions(audience);
		List<String> catalogCodes = catalogPermissions.stream().map(Permission::getCode).toList();
		Map<String, Permission> byCode = new HashMap<>();
		for (Permission p : catalogPermissions) {
			byCode.put(p.getCode(), p);
		}
		Set<String> agentMaxScopes = agent != null && StringUtils.hasText(agent.getMaxScopes())
				? new LinkedHashSet<>(parseScopes(agent.getMaxScopes()))
				: null;

		final UUID checkUserId = userId;
		List<String> entitled = catalogCodes.stream()
				.filter(scope -> isEntitled(tenantId, checkUserId, scope, byCode.get(scope)))
				.filter(scope -> agentMaxScopes == null || agentMaxScopes.contains(scope))
				.toList();
		if (entitled.isEmpty()) {
			throw BusinessException.forbidden("No entitled gateway scope for this tenant or user");
		}
		List<String> scopes = normalizeScopes(request.getScopes(), entitled);
		if (request.getExpiresAt() != null && request.getExpiresAt().isBefore(OffsetDateTime.now())) {
			throw BusinessException.badRequest("expiresAt is in the past");
		}
		String plaintext = newPlaintext();
		AgentApiKey row = new AgentApiKey();
		row.setId(UUID.randomUUID());
		row.setTenantId(tenantId);
		row.setAgentId(agent != null ? agent.getId() : null);
		row.setUserId(userId);
		row.setName(request.getName().trim());
		row.setKeyPrefix(plaintext.substring(0, Math.min(PREFIX_DISPLAY_LEN, plaintext.length())));
		row.setKeyHash(TokenHashes.sha256Hex(plaintext));
		row.setAudience(audience);
		row.setScopes(String.join(" ", scopes));
		row.setEnabled(true);
		row.setExpiresAt(request.getExpiresAt());
		row.setCreatedBy(AuthContext.getUserId());
		agentApiKeyMapper.insert(row);
		auditService.record(AuditService.AGENT_KEY_CREATED, tenantId, AuthContext.getUserId(), true,
				"{\"id\":\"" + row.getId() + "\",\"aud\":\"" + audience + "\"}");
		if (adminAuditService != null) {
			adminAuditService.record("agent_api_keys", row.getId(), AdminAuditService.CREATE, null,
					AdminAuditService.snapshot("id", row.getId(), "tenantId", tenantId, "agentId", row.getAgentId(),
							"userId", userId, "name", row.getName(), "audience", audience, "scopes", row.getScopes()));
		}
		return toResponse(agentApiKeyMapper.findById(row.getId()), plaintext, agent, resolveUserLabel(userId));
	}

	@Transactional
	public void revoke(UUID tenantId, UUID id) {
		authorization.requireTenantAccess(tenantId);
		AgentApiKey row = agentApiKeyMapper.findById(id);
		if (row == null || !tenantId.equals(row.getTenantId())) {
			throw BusinessException.notFound("Agent API key not found");
		}
		if (row.getRevokedAt() != null) {
			return;
		}
		agentApiKeyMapper.revoke(id, OffsetDateTime.now());
		lastUsedGate.invalidate(id);
		auditService.record(AuditService.AGENT_KEY_REVOKED, tenantId, AuthContext.getUserId(), true,
				"{\"id\":\"" + id + "\"}");
		if (adminAuditService != null) {
			adminAuditService.record("agent_api_keys", id, AdminAuditService.DELETE,
					AdminAuditService.snapshot("id", row.getId(), "name", row.getName(), "enabled", row.getEnabled()),
					AdminAuditService.snapshot("id", row.getId(), "enabled", false));
		}
	}

	/** 网关验 sk_live_；响应形状与 JWT introspect 对齐。 */
	public TokenIntrospectResponse introspect(String apiKey) {
		TokenIntrospectResponse inactive = new TokenIntrospectResponse();
		inactive.setActive(false);
		if (!StringUtils.hasText(apiKey) || !apiKey.startsWith(PREFIX)) {
			return inactive;
		}
		AgentApiKey row = agentApiKeyMapper.findByKeyHash(TokenHashes.sha256Hex(apiKey.trim()));
		if (row == null || !Boolean.TRUE.equals(row.getEnabled()) || row.getRevokedAt() != null) {
			return inactive;
		}
		if (row.getExpiresAt() != null && row.getExpiresAt().isBefore(OffsetDateTime.now())) {
			return inactive;
		}
		String tenantStatus = principalLiveCache.tenantStatus(row.getTenantId(), () -> {
			Tenant tenant = tenantMapper.findById(row.getTenantId());
			return tenant == null ? null : tenant.getStatus();
		});
		if (!"ACTIVE".equals(tenantStatus)) {
			return inactive;
		}
		Agent agent = null;
		if (row.getAgentId() != null && agentMapper != null) {
			agent = principalLiveCache != null
					? principalLiveCache.agent(row.getAgentId(), () -> agentMapper.findById(row.getAgentId()))
					: agentMapper.findById(row.getAgentId());
			if (agent == null || !"ACTIVE".equals(agent.getStatus())) {
				if (principalLiveCache != null) {
					principalLiveCache.invalidateAgent(row.getAgentId());
				}
				return inactive;
			}
			if (StringUtils.hasText(agent.getAllowedAudiences())) {
				List<String> allowedAudiences = Arrays.stream(agent.getAllowedAudiences().split(","))
						.map(String::trim)
						.map(s -> s.toLowerCase(Locale.ROOT))
						.filter(StringUtils::hasText)
						.toList();
				if (!allowedAudiences.isEmpty()
						&& (row.getAudience() == null || !allowedAudiences.contains(row.getAudience().toLowerCase(Locale.ROOT)))) {
					return inactive;
				}
			}
		}
		UUID actingUserId = row.getUserId();
		if (actingUserId != null) {
			String userStatus = principalLiveCache.userStatus(actingUserId, () -> {
				User user = userMapper.findById(actingUserId);
				return user == null ? null : user.getStatus();
			});
			if (!"ACTIVE".equals(userStatus)) {
				return inactive;
			}
			String membershipStatus = principalLiveCache.membershipStatus(row.getTenantId(), actingUserId, () -> {
				TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(row.getTenantId(), actingUserId);
				return membership == null ? null : membership.getStatus();
			});
			if (!"ACTIVE".equals(membershipStatus)) {
				return inactive;
			}
		}
		UUID subject = actingUserId != null ? actingUserId : row.getId();
		Map<String, Permission> byCode = loadPermissionByCodeMap();
		Set<String> agentMaxScopes = agent != null && StringUtils.hasText(agent.getMaxScopes())
				? new LinkedHashSet<>(parseScopes(agent.getMaxScopes()))
				: null;
		List<String> liveScopes = parseScopes(row.getScopes()).stream()
				.filter(scope -> isLiveScope(row.getTenantId(), actingUserId, scope, byCode.get(scope)))
				.filter(scope -> agentMaxScopes == null || agentMaxScopes.contains(scope))
				.toList();
		if (liveScopes.isEmpty()) {
			return inactive;
		}
		maybeTouchLastUsed(row.getId());
		TokenIntrospectResponse response = new TokenIntrospectResponse();
		response.setActive(true);
		response.setUserId(subject);
		response.setTenantId(row.getTenantId());
		if (agent != null) {
			response.setAgentId(agent.getId());
			response.setAgentCode(agent.getCode());
			response.setDelegationMode(agent.getDelegationMode());
			if ("ON_BEHALF_OF".equals(agent.getDelegationMode())) {
				response.setActorSubject("agent:" + agent.getCode());
			}
		}
		else {
			response.setAgentId(row.getAgentId());
			response.setDelegationMode(actingUserId != null ? "ON_BEHALF_OF" : "AUTONOMOUS");
			if (actingUserId != null) {
				response.setActorSubject("agent-key:" + row.getId());
			}
		}
		response.setAud(row.getAudience());
		response.setJti(row.getId().toString());
		response.setScope(liveScopes);
		response.setPermissions(liveScopes);
		response.setExpiresAt(row.getExpiresAt() == null ? null : row.getExpiresAt().toInstant());
		return response;
	}

	private void maybeTouchLastUsed(UUID keyId) {
		if (lastUsedGate.getIfPresent(keyId) != null) {
			return;
		}
		lastUsedGate.put(keyId, Boolean.TRUE);
		try {
			agentApiKeyMapper.touchLastUsed(keyId, OffsetDateTime.now());
		}
		catch (RuntimeException ignored) {
			lastUsedGate.invalidate(keyId);
		}
	}

	private List<Permission> cachedGatewayScopes() {
		if (permissionMapper == null) {
			return List.of();
		}
		if (principalLiveCache != null) {
			return principalLiveCache.gatewayScopes(permissionMapper::findGatewayScopes);
		}
		List<Permission> rows = permissionMapper.findGatewayScopes();
		return rows == null ? List.of() : rows;
	}

	private List<Permission> loadScopePermissions(String audienceFilter) {
		List<Permission> dbRows = cachedGatewayScopes();
		if (dbRows != null && !dbRows.isEmpty()) {
			return dbRows.stream()
					.filter(p -> audienceFilter == null || audienceFilter.equalsIgnoreCase(p.getGatewayAudience()))
					.toList();
		}
		List<Permission> fallback = new ArrayList<>();
		for (Map.Entry<String, List<String>> entry : DEFAULT_AUDIENCE_SCOPES.entrySet()) {
			if (audienceFilter != null && !audienceFilter.equals(entry.getKey())) {
				continue;
			}
			for (String code : entry.getValue()) {
				Permission p = new Permission();
				p.setCode(code);
				p.setName(code);
				p.setKind("SCOPE");
				p.setGatewayAudience(entry.getKey());
				p.setAppCode(defaultAppCode(code));
				p.setPrivilegedMachineOnly(PrivilegedScopes.isPrivileged(code));
				p.setAutoGrantOnAppAccess(!PrivilegedScopes.isPrivileged(code));
				p.setRiskLevel(defaultRiskLevel(code));
				fallback.add(p);
			}
		}
		return fallback;
	}

	private Map<String, Permission> loadPermissionByCodeMap() {
		List<Permission> dbRows = cachedGatewayScopes();
		if (dbRows == null || dbRows.isEmpty()) {
			return Map.of();
		}
		Map<String, Permission> map = new HashMap<>();
		for (Permission p : dbRows) {
			map.put(p.getCode(), p);
		}
		return map;
	}

	private String evaluateEntitlementReason(UUID tenantId, UUID userId, Permission p,
			Set<String> agentMaxScopes, List<String> agentAudiences) {
		String permAudience = p.getGatewayAudience() == null ? null : p.getGatewayAudience().trim().toLowerCase(Locale.ROOT);
		if (agentAudiences != null && (permAudience == null || !agentAudiences.contains(permAudience))) {
			return "关联智能体不允许目标网关 " + p.getGatewayAudience();
		}
		if (agentMaxScopes != null && !agentMaxScopes.contains(p.getCode())) {
			return "超出关联智能体的 maxScopes 上限";
		}
		boolean privileged = Boolean.TRUE.equals(p.getPrivilegedMachineOnly()) || PrivilegedScopes.isPrivileged(p.getCode());
		if (privileged && !authorization.isPlatformAdmin()) {
			return "仅平台超级管理员可签发";
		}
		if (StringUtils.hasText(p.getAppCode()) && !hasProduct(tenantId, userId, p.getAppCode())) {
			return userId != null
					? "租户或代办人未开通应用 " + p.getAppCode()
					: "租户未开通应用 " + p.getAppCode();
		}
		return null;
	}

	/** 优先按数据库 permissions 元数据校验；当单测未 stub PermissionMapper 时回落内置规则。 */
	private boolean isEntitled(UUID tenantId, UUID userId, String scope, Permission metadata) {
		if (metadata != null) {
			if (Boolean.TRUE.equals(metadata.getPrivilegedMachineOnly()) || PrivilegedScopes.isPrivileged(scope)) {
				return authorization.isPlatformAdmin();
			}
			if (StringUtils.hasText(metadata.getAppCode())) {
				return hasProduct(tenantId, userId, metadata.getAppCode());
			}
			return true;
		}
		if ("ai.chat".equals(scope)) {
			return true;
		}
		if (PrivilegedScopes.WORKFLOW_INVOKE.equals(scope)) {
			return authorization.isPlatformAdmin();
		}
		String appCode = appCodeFromAgentScope(scope);
		if (appCode != null) {
			return hasProduct(tenantId, userId, appCode);
		}
		return false;
	}

	/**
	 * 验票时再核开通。应用开通结果走 10 秒缓存；密钥吊销和过期仍每次查库。
	 * workflow.invoke 已签发则不再查管理员身份。
	 */
	private boolean isLiveScope(UUID tenantId, UUID userId, String scope, Permission metadata) {
		if (metadata != null) {
			if (StringUtils.hasText(metadata.getAppCode())) {
				return liveProduct(tenantId, userId, metadata.getAppCode());
			}
			return true;
		}
		if ("ai.chat".equals(scope) || PrivilegedScopes.WORKFLOW_INVOKE.equals(scope)) {
			return true;
		}
		String appCode = appCodeFromAgentScope(scope);
		if (appCode != null) {
			return liveProduct(tenantId, userId, appCode);
		}
		return false;
	}

	private boolean liveProduct(UUID tenantId, UUID userId, String appCode) {
		return principalLiveCache.productAccess(tenantId, userId, appCode,
				() -> hasProduct(tenantId, userId, appCode));
	}

	private boolean hasProduct(UUID tenantId, UUID userId, String appCode) {
		App app = appMapper.findByTenantIdAndCode(tenantId, appCode);
		if (app == null || !Boolean.TRUE.equals(app.getEnabled())) {
			return false;
		}
		if (userId == null) {
			return true;
		}
		return userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(tenantId, userId, app.getId()) != null;
	}

	private void requireActiveMember(UUID tenantId, UUID userId) {
		User user = userMapper.findById(userId);
		if (user == null || !"ACTIVE".equals(user.getStatus())) {
			throw BusinessException.badRequest("userId is not an active user");
		}
		TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId);
		if (membership == null || !"ACTIVE".equals(membership.getStatus())) {
			throw BusinessException.badRequest("user is not an active member of this tenant");
		}
	}

	private Map<UUID, Agent> loadAgentsMap(UUID tenantId) {
		if (agentMapper == null) {
			return Map.of();
		}
		List<Agent> rows = agentMapper.findByTenantId(tenantId);
		if (rows == null || rows.isEmpty()) {
			return Map.of();
		}
		Map<UUID, Agent> map = new HashMap<>();
		for (Agent a : rows) {
			map.put(a.getId(), a);
		}
		return map;
	}

	private Map<UUID, String> loadUserLabels(List<AgentApiKey> rows) {
		if (userMapper == null || rows == null || rows.isEmpty()) {
			return Map.of();
		}
		List<UUID> ids = rows.stream()
				.map(AgentApiKey::getUserId)
				.filter(id -> id != null)
				.distinct()
				.toList();
		if (ids.isEmpty()) {
			return Map.of();
		}
		List<User> users = userMapper.findByIds(ids);
		if (users == null || users.isEmpty()) {
			return Map.of();
		}
		Map<UUID, String> labels = new HashMap<>();
		for (User user : users) {
			labels.put(user.getId(), userLabel(user));
		}
		return labels;
	}

	private String resolveUserLabel(UUID userId) {
		if (userId == null || userMapper == null) {
			return null;
		}
		return userLabel(userMapper.findById(userId));
	}

	private static String userLabel(User user) {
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

	/** {@code agent.<app>.<action>} 里的 app。权限目录没写 app_code 时用它判断开通。 */
	private static String appCodeFromAgentScope(String code) {
		if (code == null || !code.startsWith("agent.")) {
			return null;
		}
		String[] parts = code.split("\\.");
		if (parts.length < 3 || !StringUtils.hasText(parts[1])) {
			return null;
		}
		return parts[1];
	}

	private static String defaultAppCode(String code) {
		return appCodeFromAgentScope(code);
	}

	private static String defaultRiskLevel(String code) {
		if (PrivilegedScopes.isPrivileged(code)) {
			return "PRIVILEGED";
		}
		if (code != null && code.endsWith(".propose")) {
			return "PROPOSE";
		}
		return "READ";
	}

	private static List<String> normalizeScopes(List<String> requested, List<String> allowed) {
		if (requested == null || requested.isEmpty()) {
			return allowed;
		}
		Set<String> allowedSet = new LinkedHashSet<>(allowed);
		List<String> granted = new ArrayList<>();
		for (String raw : requested) {
			if (!StringUtils.hasText(raw)) {
				continue;
			}
			String scope = raw.trim();
			if (!allowedSet.contains(scope)) {
				throw BusinessException.forbidden("scope not entitled for this tenant or user: " + scope);
			}
			if (!granted.contains(scope)) {
				granted.add(scope);
			}
		}
		if (granted.isEmpty()) {
			return allowed;
		}
		return granted;
	}

	private String newPlaintext() {
		byte[] bytes = new byte[32];
		secureRandom.nextBytes(bytes);
		return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private static List<String> parseScopes(String scopes) {
		if (!StringUtils.hasText(scopes)) {
			return List.of();
		}
		return Arrays.stream(scopes.trim().split("\\s+")).filter(StringUtils::hasText).toList();
	}

	private static AgentApiKeyResponse toResponse(AgentApiKey row, String plaintext, Agent agent, String userLabel) {
		AgentApiKeyResponse response = new AgentApiKeyResponse();
		response.setId(row.getId());
		response.setTenantId(row.getTenantId());
		response.setAgentId(row.getAgentId());
		if (agent != null) {
			response.setAgentCode(agent.getCode());
			response.setAgentName(agent.getName());
			response.setDelegationMode(agent.getDelegationMode());
		}
		response.setUserId(row.getUserId());
		response.setUserDisplayName(userLabel);
		response.setName(row.getName());
		response.setKeyPrefix(row.getKeyPrefix());
		response.setApiKey(plaintext);
		response.setAudience(row.getAudience());
		response.setScopes(parseScopes(row.getScopes()));
		response.setEnabled(Boolean.TRUE.equals(row.getEnabled()) && row.getRevokedAt() == null);
		response.setExpiresAt(row.getExpiresAt());
		response.setLastUsedAt(row.getLastUsedAt());
		response.setCreatedAt(row.getCreatedAt());
		response.setRevokedAt(row.getRevokedAt());
		return response;
	}
}
