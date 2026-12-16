package com.mcpgateway.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.mcpgateway.common.BusinessException;
import com.mcpgateway.common.RequestIds;
import com.mcpgateway.config.McpHttpClients;
import com.mcpgateway.config.McpProperties;
import com.mcpgateway.security.IamPrincipal;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/** Reads an app external user id from IAM and caches it briefly. */
@Component
public class ExternalIdClient {

	private final McpProperties properties;
	private final RestClient restClient;
	private final Cache<String, String> cache;

	public ExternalIdClient(McpProperties properties) {
		this.properties = properties;
		this.restClient = McpHttpClients.create(properties);
		int ttl = properties != null && properties.getIam() != null
				? Math.max(0, properties.getIam().getExternalIdCacheSeconds())
				: 60;
		this.cache = ttl > 0
				? Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(ttl)).maximumSize(50_000).build()
				: null;
	}

	/** 映射缺失或租户级 Key（无 user）直接 403，禁止空 acting user 出站。 */
	public String require(IamPrincipal principal, String system) {
		if (principal == null || principal.subject() == null) {
			throw BusinessException.forbidden("Acting user is required");
		}
		String externalId = find(principal, system);
		if (!StringUtils.hasText(externalId)) {
			throw BusinessException.forbidden("External id not found for " + system
					+ " (ensure acting user has bound " + system + " externalId in IAM)");
		}
		return externalId;
	}

	public String find(IamPrincipal principal, String system) {
		if (principal == null || !StringUtils.hasText(properties.getIam().getExternalIdsUrl())
				|| principal.subject() == null) {
			return null;
		}
		String cacheKey = cache != null
				? (principal.tenantId() + ":" + principal.subject() + ":" + system.toLowerCase())
				: null;
		if (cacheKey != null) {
			String hit = cache.getIfPresent(cacheKey);
			if (hit != null) {
				return hit;
			}
		}
		try {
			String url = properties.getIam().getExternalIdsUrl().replace("{userId}", principal.subject().toString());
			JsonNode root = restClient.get()
					.uri(url)
					.header("X-Internal-Api-Key",
							properties.getIam().getInternalApiKey() == null ? "" : properties.getIam().getInternalApiKey())
					.header(RequestIds.HEADER, RequestIds.currentOrEmpty())
					.retrieve()
					.body(JsonNode.class);
			if (root == null || !root.path("data").isArray()) {
				return null;
			}
			for (JsonNode row : root.path("data")) {
				if (system.equalsIgnoreCase(row.path("system").asText())
						&& (principal.tenantId() == null
						|| principal.tenantId().toString().equals(row.path("tenantId").asText()))) {
					String found = row.path("externalId").asText(null);
					if (cacheKey != null && StringUtils.hasText(found)) {
						cache.put(cacheKey, found);
					}
					return found;
				}
			}
			return null;
		}
		catch (RuntimeException ex) {
			return null;
		}
	}
}
