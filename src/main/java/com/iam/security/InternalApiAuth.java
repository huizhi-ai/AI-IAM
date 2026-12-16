package com.iam.security;

import com.iam.common.BusinessException;
import com.iam.config.IamProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;

/**
 * 内部接口 {@code X-Internal-Api-Key} 校验：
 * 支持按调用方拆分的分域内部密钥（gateway / mcp / biz-read / biz-write），
 * 同时在 {@code iam.allow-legacy-internal-api-key=true} 时兼容旧单一 {@code IAM_INTERNAL_API_KEY} 平滑过渡。
 */
@Component
@RequiredArgsConstructor
public class InternalApiAuth {

	public static final String SCOPE_AUTH_VERIFY = "internal.auth.verify";
	public static final String SCOPE_ORG_READ = "internal.org.read";
	public static final String SCOPE_USER_READ = "internal.user.read";
	public static final String SCOPE_ACCESS_READ = "internal.access.read";
	public static final String SCOPE_EXTERNAL_ID_READ = "internal.external-id.read";
	public static final String SCOPE_EXTERNAL_ID_WRITE = "internal.external-id.write";
	public static final String SCOPE_DELEGATED_MANAGE = "internal.delegated.manage";

	private static final Set<String> GATEWAY_SCOPES = Set.of(SCOPE_AUTH_VERIFY);
	private static final Set<String> MCP_SCOPES = Set.of(SCOPE_AUTH_VERIFY, SCOPE_EXTERNAL_ID_READ);
	private static final Set<String> BIZ_READ_SCOPES = Set.of(
			SCOPE_ORG_READ, SCOPE_USER_READ, SCOPE_ACCESS_READ, SCOPE_EXTERNAL_ID_READ);
	private static final Set<String> BIZ_WRITE_SCOPES = Set.of(
			SCOPE_ORG_READ, SCOPE_USER_READ, SCOPE_ACCESS_READ, SCOPE_EXTERNAL_ID_READ,
			SCOPE_EXTERNAL_ID_WRITE, SCOPE_DELEGATED_MANAGE);

	private final IamProperties iamProperties;

	public void requireKey(String apiKey) {
		requireKey(apiKey, new String[0]);
	}

	public void requireKey(String apiKey, String... requiredScopes) {
		String legacy = iamProperties.getInternalApiKey();
		boolean hasLegacy = iamProperties.isAllowLegacyInternalApiKey() && StringUtils.hasText(legacy);
		boolean hasScoped = iamProperties.hasScopedInternalKeys();

		if (!hasLegacy && !hasScoped) {
			if (iamProperties.isAllowInsecureInternalApi()) {
				return;
			}
			throw BusinessException.forbidden("IAM_INTERNAL_API_KEY is not configured");
		}
		if (!StringUtils.hasText(apiKey)) {
			throw BusinessException.forbidden("Invalid internal API key");
		}
		if (hasLegacy && constantTimeEquals(legacy, apiKey)) {
			return;
		}
		if (hasScoped) {
			IamProperties.InternalScopedKeys scoped = iamProperties.getInternalScopedKeys();
			if (requiredScopes != null && requiredScopes.length > 0) {
				if (matchesScopedKey(scoped.getGateway(), apiKey, GATEWAY_SCOPES, requiredScopes)
						|| matchesScopedKey(scoped.getMcp(), apiKey, MCP_SCOPES, requiredScopes)
						|| matchesScopedKey(scoped.getBizRead(), apiKey, BIZ_READ_SCOPES, requiredScopes)
						|| matchesScopedKey(scoped.getBizWrite(), apiKey, BIZ_WRITE_SCOPES, requiredScopes)) {
					return;
				}
			}
			if (isAnyKnownScopedKey(scoped, apiKey)) {
				throw BusinessException.forbidden("Internal API key lacks required scope");
			}
		}
		throw BusinessException.forbidden("Invalid internal API key");
	}

	private static boolean isAnyKnownScopedKey(IamProperties.InternalScopedKeys scoped, String apiKey) {
		return (StringUtils.hasText(scoped.getGateway()) && constantTimeEquals(scoped.getGateway(), apiKey))
				|| (StringUtils.hasText(scoped.getMcp()) && constantTimeEquals(scoped.getMcp(), apiKey))
				|| (StringUtils.hasText(scoped.getBizRead()) && constantTimeEquals(scoped.getBizRead(), apiKey))
				|| (StringUtils.hasText(scoped.getBizWrite()) && constantTimeEquals(scoped.getBizWrite(), apiKey));
	}

	private static boolean matchesScopedKey(String expectedKey, String actualKey,
			Set<String> grantedScopes, String... requiredScopes) {
		if (!StringUtils.hasText(expectedKey) || !constantTimeEquals(expectedKey, actualKey)) {
			return false;
		}
		if (requiredScopes == null || requiredScopes.length == 0) {
			return true;
		}
		for (String required : requiredScopes) {
			if (StringUtils.hasText(required) && !grantedScopes.contains(required)) {
				return false;
			}
		}
		return true;
	}

	private static boolean constantTimeEquals(String expected, String actual) {
		return MessageDigest.isEqual(
				expected.getBytes(StandardCharsets.UTF_8),
				actual.getBytes(StandardCharsets.UTF_8));
	}
}
