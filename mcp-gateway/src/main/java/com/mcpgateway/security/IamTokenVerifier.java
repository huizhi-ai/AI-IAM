package com.mcpgateway.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.mcpgateway.common.BusinessException;
import com.mcpgateway.common.RequestIds;
import com.mcpgateway.config.McpHttpClients;
import com.mcpgateway.config.McpProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 必须校验 iss/aud=mcp；支持双公钥 RS256 轮换、act 委托声明及短时 introspect 缓存，降低回打 IAM 放大。
 */
@Component
public class IamTokenVerifier {

	private final McpProperties.Iam iam;
	private final RestClient restClient;
	private final ObjectMapper objectMapper;
	private final SecretKey hmacKey;
	private final RSAPublicKey rsaPublicKey;
	private final RSAPublicKey previousRsaPublicKey;
	private final Cache<String, IamPrincipal> introspectCache;

	public IamTokenVerifier(McpProperties properties, ObjectMapper objectMapper) {
		this.iam = properties.getIam();
		this.objectMapper = objectMapper;
		this.restClient = McpHttpClients.create(properties);
		this.hmacKey = StringUtils.hasText(iam.getJwtSecret())
				? Keys.hmacShaKeyFor(iam.getJwtSecret().getBytes(StandardCharsets.UTF_8))
				: null;
		this.rsaPublicKey = StringUtils.hasText(iam.getJwtPublicKeyPem())
				? readPublicKey(iam.getJwtPublicKeyPem())
				: null;
		this.previousRsaPublicKey = StringUtils.hasText(iam.getJwtPreviousPublicKeyPem())
				? readPublicKey(iam.getJwtPreviousPublicKeyPem())
				: null;
		int ttl = Math.max(0, iam.getIntrospectCacheSeconds());
		this.introspectCache = ttl > 0
				? Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(ttl)).maximumSize(20_000).build()
				: null;
	}

	public IamPrincipal verify(String bearerToken, String expectedAudience) {
		if (!StringUtils.hasText(bearerToken)) {
			throw BusinessException.unauthorized("Missing access token");
		}
		if (bearerToken.startsWith("sk_")) {
			return fromAgentKey(bearerToken, expectedAudience);
		}
		if (rsaPublicKey != null || hmacKey != null) {
			return fromLocalJwt(bearerToken, expectedAudience);
		}
		return fromIntrospect(bearerToken, expectedAudience);
	}

	private IamPrincipal fromAgentKey(String apiKey, String expectedAudience) {
		String cacheKey = introspectCache != null ? "ak:" + expectedAudience + ":" + sha256(apiKey) : null;
		if (cacheKey != null) {
			IamPrincipal cached = introspectCache.getIfPresent(cacheKey);
			if (cached != null) {
				return cached;
			}
		}
		String url = StringUtils.hasText(iam.getAgentKeyIntrospectUrl())
				? iam.getAgentKeyIntrospectUrl()
				: iam.getIssuer() + "/api/v1/internal/agent-keys/introspect";
		try {
			JsonNode root = restClient.post()
					.uri(url)
					.header("X-Internal-Api-Key", iam.getInternalApiKey() == null ? "" : iam.getInternalApiKey())
					.header(RequestIds.HEADER, RequestIds.currentOrEmpty())
					.contentType(MediaType.APPLICATION_JSON)
					.body(Map.of("apiKey", apiKey))
					.retrieve()
					.body(JsonNode.class);
			IamPrincipal principal = principalFromIntrospectBody(root, expectedAudience);
			if (cacheKey != null) {
				introspectCache.put(cacheKey, principal);
			}
			return principal;
		}
		catch (BusinessException ex) {
			throw ex;
		}
		catch (RuntimeException ex) {
			throw BusinessException.unauthorized("Agent API key introspection failed");
		}
	}

	private IamPrincipal fromLocalJwt(String token, String expectedAudience) {
		try {
			Claims claims = parseJwtWithRotation(token);
			if (StringUtils.hasText(iam.getIssuer()) && !iam.getIssuer().equals(claims.getIssuer())) {
				throw BusinessException.unauthorized("Invalid issuer");
			}
			String aud = claims.getAudience() == null || claims.getAudience().isEmpty()
					? null
					: claims.getAudience().iterator().next();
			if (!expectedAudience.equals(aud)) {
				throw BusinessException.unauthorized("Invalid audience");
			}
			String actor = null;
			Object actRaw = claims.get("act");
			if (actRaw instanceof Map<?, ?> map && map.get("sub") != null) {
				actor = String.valueOf(map.get("sub"));
			}
			return new IamPrincipal(
					UUID.fromString(claims.getSubject()),
					parseUuid(claims.get("tenantId")),
					aud,
					claimList(claims, "scope", "permissions"),
					claims.getId(),
					parseUuid(claims.get("agentId")),
					claims.get("agentCode", String.class),
					actor != null ? "ON_BEHALF_OF" : "USER_EXCHANGE",
					actor);
		}
		catch (BusinessException ex) {
			throw ex;
		}
		catch (RuntimeException ex) {
			throw BusinessException.unauthorized("Not authenticated or token expired");
		}
	}

	private Claims parseJwtWithRotation(String token) {
		if (rsaPublicKey != null) {
			try {
				return Jwts.parser().verifyWith(rsaPublicKey).build().parseSignedClaims(token).getPayload();
			}
			catch (JwtException | IllegalArgumentException ex) {
				if (previousRsaPublicKey != null) {
					return Jwts.parser().verifyWith(previousRsaPublicKey).build().parseSignedClaims(token).getPayload();
				}
				throw ex;
			}
		}
		return Jwts.parser().verifyWith(hmacKey).build().parseSignedClaims(token).getPayload();
	}

	private IamPrincipal fromIntrospect(String token, String expectedAudience) {
		if (!StringUtils.hasText(iam.getIntrospectUrl())) {
			throw BusinessException.unauthorized("IAM verifier is not configured");
		}
		String cacheKey = introspectCache != null ? "tk:" + expectedAudience + ":" + sha256(token) : null;
		if (cacheKey != null) {
			IamPrincipal cached = introspectCache.getIfPresent(cacheKey);
			if (cached != null) {
				return cached;
			}
		}
		try {
			JsonNode root = restClient.post()
					.uri(iam.getIntrospectUrl())
					.header("X-Internal-Api-Key", iam.getInternalApiKey() == null ? "" : iam.getInternalApiKey())
					.header(RequestIds.HEADER, RequestIds.currentOrEmpty())
					.contentType(MediaType.APPLICATION_JSON)
					.body(Map.of("token", token))
					.retrieve()
					.body(JsonNode.class);
			IamPrincipal principal = principalFromIntrospectBody(root, expectedAudience);
			if (cacheKey != null) {
				introspectCache.put(cacheKey, principal);
			}
			return principal;
		}
		catch (BusinessException ex) {
			throw ex;
		}
		catch (RuntimeException ex) {
			throw BusinessException.unauthorized("Token introspection failed");
		}
	}

	private IamPrincipal principalFromIntrospectBody(JsonNode root, String expectedAudience) {
		JsonNode data = root == null ? null : root.path("data");
		if (data == null || !data.path("active").asBoolean(false)) {
			throw BusinessException.unauthorized("Token inactive");
		}
		String aud = data.path("aud").asText(null);
		if (!expectedAudience.equals(aud)) {
			throw BusinessException.unauthorized("Invalid audience");
		}
		List<String> scopes = new ArrayList<>();
		data.path("scope").forEach(n -> scopes.add(n.asText()));
		if (scopes.isEmpty()) {
			data.path("permissions").forEach(n -> scopes.add(n.asText()));
		}
		return new IamPrincipal(
				UUID.fromString(data.path("userId").asText()),
				parseUuid(data.path("tenantId").asText(null)),
				aud,
				scopes,
				data.path("jti").asText(null),
				parseUuid(data.path("agentId").asText(null)),
				textOrNull(data, "agentCode"),
				textOrNull(data, "delegationMode"),
				textOrNull(data, "actorSubject"));
	}

	private static String textOrNull(JsonNode node, String field) {
		JsonNode v = node.get(field);
		if (v == null || v.isNull()) {
			return null;
		}
		String text = v.asText();
		return StringUtils.hasText(text) ? text : null;
	}

	private static String sha256(String value) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static List<String> claimList(Claims claims, String primary, String fallback) {
		Object raw = claims.get(primary);
		if (raw == null) {
			raw = claims.get(fallback);
		}
		if (raw instanceof List<?> list) {
			return list.stream().map(String::valueOf).toList();
		}
		if (raw == null) {
			return List.of();
		}
		return List.of(String.valueOf(raw).split("[\\s,]+"));
	}

	private static UUID parseUuid(Object raw) {
		if (raw == null) {
			return null;
		}
		String value = String.valueOf(raw).trim();
		if (!StringUtils.hasText(value) || "null".equals(value)) {
			return null;
		}
		try {
			return UUID.fromString(value);
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

	private static RSAPublicKey readPublicKey(String pem) {
		try {
			String stripped = pem.replace("-----BEGIN PUBLIC KEY-----", "")
					.replace("-----END PUBLIC KEY-----", "")
					.replaceAll("\\s", "");
			byte[] der = Base64.getDecoder().decode(stripped);
			return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
		}
		catch (Exception ex) {
			throw new IllegalStateException("Invalid IAM public key PEM", ex);
		}
	}
}
