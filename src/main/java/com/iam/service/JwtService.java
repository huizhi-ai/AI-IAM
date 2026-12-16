package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.config.IamProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class JwtService {

	private final IamProperties iamProperties;
	private final SecretKey hmacKey;
	private final PrivateKey rsaPrivateKey;
	private final PublicKey rsaPublicKey;
	private final PublicKey previousRsaPublicKey;

	public JwtService(IamProperties iamProperties) {
		this.iamProperties = iamProperties;
		String secret = iamProperties.getJwtSecret() == null ? "" : iamProperties.getJwtSecret();
		byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
		if (iamProperties.useRsa()) {
			this.hmacKey = keyBytes.length >= 32 ? Keys.hmacShaKeyFor(keyBytes) : null;
			this.rsaPrivateKey = readPrivateKey(iamProperties.getJwtPrivateKeyPem());
			this.rsaPublicKey = StringUtils.hasText(iamProperties.getJwtPublicKeyPem())
					? readPublicKey(iamProperties.getJwtPublicKeyPem())
					: publicFromPrivate(this.rsaPrivateKey);
		}
		else {
			this.hmacKey = Keys.hmacShaKeyFor(keyBytes);
			this.rsaPrivateKey = null;
			this.rsaPublicKey = StringUtils.hasText(iamProperties.getJwtPublicKeyPem())
					? readPublicKey(iamProperties.getJwtPublicKeyPem())
					: null;
		}
		this.previousRsaPublicKey = StringUtils.hasText(iamProperties.getJwtPreviousPublicKeyPem())
				? readPublicKey(iamProperties.getJwtPreviousPublicKeyPem())
				: null;
	}

	public String createAccessToken(AccessTokenClaims tokenClaims) {
		Instant now = Instant.now();
		Instant expiresAt = now.plusSeconds(iamProperties.getAccessTokenExpireMinutes() * 60L);
		String audience = StringUtils.hasText(tokenClaims.audience())
				? tokenClaims.audience()
				: iamProperties.getDefaultAudience();
		String jti = StringUtils.hasText(tokenClaims.jti()) ? tokenClaims.jti() : UUID.randomUUID().toString();
		var builder = Jwts.builder()
				.id(jti)
				.issuer(iamProperties.getIssuer())
				.subject(tokenClaims.userId().toString())
				.audience().add(audience).and()
				.claim("roles", tokenClaims.roles())
				// 权限码只放 scope 一份；解析仍兼容旧 token 的 permissions（见 resolvePermissions）。
				// 不再重复写 permissions，避免请求头随权限增多超过下游 8KB 上限。
				.claim("scope", tokenClaims.permissions())
				.issuedAt(Date.from(now))
				.expiration(Date.from(expiresAt));
		if (tokenClaims.tenantId() != null) {
			builder.claim("tenantId", tokenClaims.tenantId().toString());
		}
		if (StringUtils.hasText(tokenClaims.app())) {
			builder.claim("app", tokenClaims.app());
		}
		if (StringUtils.hasText(tokenClaims.dataScope())) {
			builder.claim("dataScope", tokenClaims.dataScope());
		}
		if (StringUtils.hasText(tokenClaims.authMethod())) {
			// OAuth 2.0 / OIDC standard Authentication Methods References claim.
			builder.claim("amr", List.of(tokenClaims.authMethod()));
		}
		if (tokenClaims.orgUnitIds() != null && !tokenClaims.orgUnitIds().isEmpty()) {
			builder.claim("orgUnitIds", tokenClaims.orgUnitIds().stream().map(UUID::toString).toList());
		}
		if (StringUtils.hasText(tokenClaims.actorSubject())) {
			// RFC 8693 act (actor / delegation) claim.
			builder.claim("act", Map.of("sub", tokenClaims.actorSubject().trim()));
		}
		if (iamProperties.useRsa()) {
			builder.header().keyId(iamProperties.getJwtKeyId()).and();
			builder.signWith(rsaPrivateKey);
		}
		else {
			builder.signWith(hmacKey);
		}
		return builder.compact();
	}

	public String createAccessToken(UUID userId, List<String> roles, UUID tenantId) {
		return createAccessToken(new AccessTokenClaims(userId, tenantId, roles, List.of(), null));
	}

	public long accessTokenExpiresInSeconds() {
		return iamProperties.getAccessTokenExpireMinutes() * 60L;
	}

	public Claims parseAndValidate(String token) {
		if (!iamProperties.useRsa()) {
			try {
				return Jwts.parser().verifyWith(hmacKey).build().parseSignedClaims(token).getPayload();
			}
			catch (JwtException | IllegalArgumentException | ClassCastException hmacEx) {
				Claims rsaClaims = tryParseWithRsaKeys(token);
				if (rsaClaims != null) {
					return rsaClaims;
				}
				throw BusinessException.unauthorized("Not authenticated or token expired");
			}
		}
		Claims rsaClaims = tryParseWithRsaKeys(token);
		if (rsaClaims != null) {
			return rsaClaims;
		}
		throw BusinessException.unauthorized("Not authenticated or token expired");
	}

	private Claims tryParseWithRsaKeys(String token) {
		if (rsaPublicKey != null) {
			try {
				return Jwts.parser().verifyWith((RSAPublicKey) rsaPublicKey).build().parseSignedClaims(token).getPayload();
			}
			catch (JwtException | IllegalArgumentException | ClassCastException ignored) {
				// try previous key
			}
		}
		if (previousRsaPublicKey != null) {
			try {
				return Jwts.parser().verifyWith((RSAPublicKey) previousRsaPublicKey).build()
						.parseSignedClaims(token).getPayload();
			}
			catch (JwtException | IllegalArgumentException | ClassCastException ignored) {
				// fall through
			}
		}
		return null;
	}

	public String resolveActorSubject(Claims claims) {
		Object act = claims.get("act");
		if (act instanceof Map<?, ?> map) {
			Object sub = map.get("sub");
			if (sub != null && StringUtils.hasText(String.valueOf(sub))) {
				return String.valueOf(sub).trim();
			}
		}
		return null;
	}

	public UUID resolveUserId(Claims claims) {
		String subject = claims.getSubject();
		if (!StringUtils.hasText(subject)) {
			throw BusinessException.unauthorized("Not authenticated or token expired");
		}
		try {
			return UUID.fromString(subject);
		}
		catch (IllegalArgumentException ex) {
			throw BusinessException.unauthorized("Not authenticated or token expired");
		}
	}

	public List<String> resolveRoles(Claims claims) {
		return resolveClaimList(claims, "roles");
	}

	public List<String> resolvePermissions(Claims claims) {
		List<String> scope = resolveClaimList(claims, "scope");
		if (!scope.isEmpty()) {
			return scope;
		}
		return resolveClaimList(claims, "permissions");
	}

	public String resolveApp(Claims claims) {
		String app = readStringClaim(claims, "app");
		if (StringUtils.hasText(app)) {
			return app;
		}
		return readStringClaim(claims, "product");
	}

	/** @deprecated use {@link #resolveApp(Claims)} */
	@Deprecated
	public String resolveProduct(Claims claims) {
		return resolveApp(claims);
	}

	public String resolveAudience(Claims claims) {
		if (claims.getAudience() != null && !claims.getAudience().isEmpty()) {
			return claims.getAudience().iterator().next();
		}
		return readStringClaim(claims, "aud");
	}

	public String resolveJti(Claims claims) {
		return claims.getId();
	}

	public String resolveIssuer(Claims claims) {
		return claims.getIssuer();
	}

	public String resolveDataScope(Claims claims) {
		return readStringClaim(claims, "dataScope");
	}

	public List<String> resolveAuthenticationMethods(Claims claims) {
		return resolveClaimList(claims, "amr");
	}

	public List<UUID> resolveOrgUnitIds(Claims claims) {
		List<String> raw = resolveClaimList(claims, "orgUnitIds");
		List<UUID> ids = new ArrayList<>();
		for (String value : raw) {
			try {
				ids.add(UUID.fromString(value));
			}
			catch (IllegalArgumentException ignored) {
				// 忽略损坏的历史 claim
			}
		}
		return ids;
	}

	private static String readStringClaim(Claims claims, String claimName) {
		Object raw = claims.get(claimName);
		if (raw == null) {
			return null;
		}
		String value = String.valueOf(raw).trim();
		return StringUtils.hasText(value) ? value : null;
	}

	public UUID resolveTenantId(Claims claims) {
		Object raw = claims.get("tenantId");
		if (raw == null) {
			return null;
		}
		String value = String.valueOf(raw).trim();
		if (!StringUtils.hasText(value)) {
			return null;
		}
		try {
			return UUID.fromString(value);
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

	public Instant resolveExpiresAt(Claims claims) {
		Date expiration = claims.getExpiration();
		return expiration == null ? null : expiration.toInstant();
	}

	public boolean isAllowedAudience(String audience) {
		if (!StringUtils.hasText(audience)) {
			return false;
		}
		return iamProperties.resolveAllowedAudiences().contains(audience);
	}

	/** JWKS 公钥集合（支持 current + previous 双公钥平滑轮换）。HS256 环境返回空，网关应改走 introspect。 */
	public Map<String, Object> jwks() {
		if (!iamProperties.useRsa() || rsaPublicKey == null) {
			return Map.of("keys", List.of());
		}
		List<Map<String, Object>> keys = new ArrayList<>();
		keys.add(toRsaJwk((RSAPublicKey) rsaPublicKey, iamProperties.getJwtKeyId()));
		if (previousRsaPublicKey != null) {
			String prevKid = StringUtils.hasText(iamProperties.getJwtPreviousKeyId())
					? iamProperties.getJwtPreviousKeyId()
					: "iam-prev";
			keys.add(toRsaJwk((RSAPublicKey) previousRsaPublicKey, prevKid));
		}
		return Map.of("keys", keys);
	}

	private static Map<String, Object> toRsaJwk(RSAPublicKey rsa, String kid) {
		Map<String, Object> jwk = new LinkedHashMap<>();
		jwk.put("kty", "RSA");
		jwk.put("use", "sig");
		jwk.put("alg", "RS256");
		jwk.put("kid", kid);
		jwk.put("n", Base64.getUrlEncoder().withoutPadding().encodeToString(toUnsigned(rsa.getModulus().toByteArray())));
		jwk.put("e", Base64.getUrlEncoder().withoutPadding().encodeToString(toUnsigned(rsa.getPublicExponent().toByteArray())));
		return jwk;
	}

	private static List<String> resolveClaimList(Claims claims, String claimName) {
		Object raw = claims.get(claimName);
		if (raw == null) {
			return Collections.emptyList();
		}
		if (raw instanceof List<?> list) {
			return list.stream().map(String::valueOf).map(String::trim).filter(StringUtils::hasText).toList();
		}
		String value = String.valueOf(raw).trim();
		if (!StringUtils.hasText(value)) {
			return Collections.emptyList();
		}
		if (value.contains(" ")) {
			return Arrays.stream(value.split("\\s+")).filter(StringUtils::hasText).collect(Collectors.toList());
		}
		return Arrays.stream(value.split(",")).map(String::trim).filter(StringUtils::hasText).collect(Collectors.toList());
	}

	private static PublicKey publicFromPrivate(PrivateKey privateKey) {
		try {
			RSAPrivateCrtKey crt = (RSAPrivateCrtKey) privateKey;
			return KeyFactory.getInstance("RSA")
					.generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
		}
		catch (Exception ex) {
			throw new IllegalStateException("Cannot derive RSA public key", ex);
		}
	}

	private static PrivateKey readPrivateKey(String pem) {
		try {
			byte[] der = decodePem(pem, "PRIVATE KEY");
			return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
		}
		catch (Exception ex) {
			throw new IllegalStateException("Invalid IAM_JWT_PRIVATE_KEY_PEM", ex);
		}
	}

	private static PublicKey readPublicKey(String pem) {
		try {
			byte[] der = decodePem(pem, "PUBLIC KEY");
			return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
		}
		catch (Exception ex) {
			throw new IllegalStateException("Invalid IAM_JWT_PUBLIC_KEY_PEM", ex);
		}
	}

	private static byte[] decodePem(String pem, String type) {
		String stripped = pem.replace("-----BEGIN " + type + "-----", "")
				.replace("-----END " + type + "-----", "")
				.replaceAll("\\s", "");
		return Base64.getDecoder().decode(stripped);
	}

	private static byte[] toUnsigned(byte[] twosComplement) {
		if (twosComplement.length > 1 && twosComplement[0] == 0) {
			return Arrays.copyOfRange(twosComplement, 1, twosComplement.length);
		}
		return twosComplement;
	}
}
