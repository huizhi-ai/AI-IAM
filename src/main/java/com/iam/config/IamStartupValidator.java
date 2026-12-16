package com.iam.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/** 生产环境拒绝默认密钥、空的内部 introspect 密钥。 */
@Slf4j
@Component
@Order(0)
@RequiredArgsConstructor
public class IamStartupValidator implements ApplicationRunner {

	private static final Set<String> WEAK_DB_PASSWORDS = Set.of("change-me", "changeme", "postgres", "password");

	private final IamProperties iamProperties;
	private final Environment environment;

	@Override
	public void run(ApplicationArguments args) {
		boolean production = Arrays.stream(environment.getActiveProfiles())
				.anyMatch(profile -> "prod".equals(profile) || "production".equals(profile));
		if (iamProperties.isUserHardDeleteEnabled()) {
			// 只告警不阻断：UAT 也可能用 prod profile，测试用「删除用户」需要在 UAT 打开
			log.warn("IAM_USER_HARD_DELETE_ENABLED=true: platform admins can hard-delete users in the console (test only; "
					+ "keep false in production). profiles={}", Arrays.toString(environment.getActiveProfiles()));
		}
		if (!production) {
			if (!StringUtils.hasText(iamProperties.getInternalApiKey())
					&& !iamProperties.hasScopedInternalKeys()
					&& !iamProperties.isAllowInsecureInternalApi()) {
				log.warn("IAM_INTERNAL_API_KEY is empty; internal endpoints reject requests until it is set");
			}
			if (!iamProperties.useRsa() && StringUtils.hasText(iamProperties.getJwtPublicKeyPem())) {
				log.warn("IAM_JWT_PUBLIC_KEY_PEM is set while IAM_JWT_PRIVATE_KEY_PEM is empty; tokens are still signed with HS256");
			}
			log.info("IAM running in non-prod profile; HS256 is allowed");
			return;
		}
		if (iamProperties.isAllowInsecureInternalApi()) {
			throw new IllegalStateException("生产环境禁止 iam.allow-insecure-internal-api");
		}
		if (StringUtils.hasText(iamProperties.getDevAdminPassword())) {
			throw new IllegalStateException("生产环境禁止配置 IAM_DEV_ADMIN_PASSWORD");
		}
		String datasourcePassword = environment.getProperty("spring.datasource.password");
		if (StringUtils.hasText(datasourcePassword)
				&& WEAK_DB_PASSWORDS.contains(datasourcePassword.trim().toLowerCase(Locale.ROOT))) {
			throw new IllegalStateException("生产环境禁止使用已知弱/历史默认数据库密码 SPRING_DATASOURCE_PASSWORD");
		}
		boolean legacyInternalKeyActive = iamProperties.isAllowLegacyInternalApiKey()
				&& StringUtils.hasText(iamProperties.getInternalApiKey());
		if (!legacyInternalKeyActive && !iamProperties.hasScopedInternalKeys()) {
			throw new IllegalStateException(
					"生产环境必须启用有效的 IAM_INTERNAL_API_KEY（allow-legacy-internal-api-key=true）或配置分域内部密钥 IAM_INTERNAL_KEY_*");
		}
		if (legacyInternalKeyActive && !iamProperties.hasScopedInternalKeys()) {
			log.warn("生产环境建议配置分域内部密钥（IAM_INTERNAL_KEY_GATEWAY / MCP / BIZ_READ / BIZ_WRITE）并逐步停用单一 IAM_INTERNAL_API_KEY");
		}
		if (!iamProperties.getCookie().isSecure()) {
			log.warn("IAM_COOKIE_SECURE=false：生产 HTTPS 建议开启 IAM_COOKIE_SECURE=true 与独立管理台子域");
		}
		if (IamProperties.DEFAULT_JWT_SECRET.equals(iamProperties.getJwtSecret())) {
			throw new IllegalStateException("生产环境禁止使用默认 IAM_JWT_SECRET");
		}
		if (!iamProperties.useRsa()) {
			throw new IllegalStateException("生产环境必须配置 IAM_JWT_PRIVATE_KEY_PEM（RS256 + JWKS）");
		}
		if (!StringUtils.hasText(iamProperties.getJwtPublicKeyPem())) {
			throw new IllegalStateException("生产环境必须配置 IAM_JWT_PUBLIC_KEY_PEM");
		}
		IamProperties.OAuthClients oauth = iamProperties.getOauth();
		if (!StringUtils.hasText(oauth.getAiGatewayClientSecret())
				|| "changeme-ai-gateway".equals(oauth.getAiGatewayClientSecret())) {
			throw new IllegalStateException("生产环境必须配置非默认 IAM_OAUTH_AI_GATEWAY_CLIENT_SECRET");
		}
		if (!StringUtils.hasText(oauth.getMcpGatewayClientSecret())
				|| "changeme-mcp-gateway".equals(oauth.getMcpGatewayClientSecret())) {
			throw new IllegalStateException("生产环境必须配置非默认 IAM_OAUTH_MCP_GATEWAY_CLIENT_SECRET");
		}
	}
}
