package com.iam.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.iam.domain.Agent;
import com.iam.domain.Permission;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 拦截器验活状态的 10 秒本地缓存。jti 黑名单不在这里缓存否定结果，避免登出延迟生效。
 */
@Component
public class PrincipalLiveCache {

	private static final String MISSING = "__missing__";
	private static final String GATEWAY_SCOPES_KEY = "all";
	private static final Duration TTL = Duration.ofSeconds(10);

	private final Cache<UUID, String> userStatus;
	private final Cache<UUID, String> tenantStatus;
	private final Cache<String, String> membershipStatus;
	private final Cache<UUID, String> agentStatus;
	private final Cache<UUID, Optional<Agent>> agentCache;
	private final Cache<String, List<Permission>> gatewayScopesCache;
	private final Cache<String, Boolean> productAccess;

	public PrincipalLiveCache() {
		this.userStatus = Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(50_000).build();
		this.tenantStatus = Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(10_000).build();
		this.membershipStatus = Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(50_000).build();
		this.agentStatus = Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(20_000).build();
		this.agentCache = Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(20_000).build();
		this.gatewayScopesCache = Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(8).build();
		this.productAccess = Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(50_000).build();
	}

	public String userStatus(UUID userId, Supplier<String> loader) {
		return unwrap(userStatus.get(userId, id -> wrap(loader.get())));
	}

	public String tenantStatus(UUID tenantId, Supplier<String> loader) {
		return unwrap(tenantStatus.get(tenantId, id -> wrap(loader.get())));
	}

	public String membershipStatus(UUID tenantId, UUID userId, Supplier<String> loader) {
		return unwrap(membershipStatus.get(tenantId + ":" + userId, id -> wrap(loader.get())));
	}

	public String agentStatus(UUID agentId, Supplier<String> loader) {
		return unwrap(agentStatus.get(agentId, id -> wrap(loader.get())));
	}

	public Agent agent(UUID agentId, Supplier<Agent> loader) {
		if (agentId == null) {
			return null;
		}
		return agentCache.get(agentId, id -> Optional.ofNullable(loader.get())).orElse(null);
	}

	/**
	 * 密钥验票时的应用开通结果。{@code userId} 为空表示只看租户是否开通该应用。
	 * 否定结果也缓存，避免已取消的应用在 TTL 内反复打库。
	 */
	public boolean productAccess(UUID tenantId, UUID userId, String appCode, Supplier<Boolean> loader) {
		String key = productAccessKey(tenantId, userId, appCode);
		return Boolean.TRUE.equals(productAccess.get(key, k -> Boolean.TRUE.equals(loader.get())));
	}

	public List<Permission> gatewayScopes(Supplier<List<Permission>> loader) {
		List<Permission> rows = gatewayScopesCache.get(GATEWAY_SCOPES_KEY, k -> {
			List<Permission> loaded = loader.get();
			return loaded == null ? List.of() : List.copyOf(loaded);
		});
		return rows == null ? List.of() : rows;
	}

	public void invalidateUser(UUID userId) {
		if (userId != null) {
			userStatus.invalidate(userId);
		}
	}

	public void invalidateTenant(UUID tenantId) {
		if (tenantId != null) {
			tenantStatus.invalidate(tenantId);
		}
	}

	public void invalidateAgent(UUID agentId) {
		if (agentId != null) {
			agentStatus.invalidate(agentId);
			agentCache.invalidate(agentId);
		}
	}

	public void invalidateGatewayScopes() {
		gatewayScopesCache.invalidateAll();
	}

	/**
	 * 应用开通或用户分配变化后立刻丢掉缓存。{@code userId} 为空时清掉该租户下这个应用的全部条目，
	 * 包括只看租户开通、以及每个代办人的条目。
	 */
	public void invalidateProductAccess(UUID tenantId, UUID userId, String appCode) {
		if (tenantId == null || appCode == null || appCode.isBlank()) {
			return;
		}
		if (userId != null) {
			productAccess.invalidate(productAccessKey(tenantId, userId, appCode));
			return;
		}
		String prefix = tenantId + ":";
		String suffix = ":" + appCode;
		productAccess.asMap().keySet().removeIf(key -> key.startsWith(prefix) && key.endsWith(suffix));
	}

	private static String productAccessKey(UUID tenantId, UUID userId, String appCode) {
		return tenantId + ":" + (userId == null ? "-" : userId) + ":" + appCode;
	}

	private static String wrap(String value) {
		return value == null ? MISSING : value;
	}

	private static String unwrap(String value) {
		return MISSING.equals(value) ? null : value;
	}
}
