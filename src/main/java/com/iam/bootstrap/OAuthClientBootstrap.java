package com.iam.bootstrap;

import com.iam.config.FxiaokeProperties;
import com.iam.config.IamProperties;
import com.iam.config.PostgresAdvisoryLock;
import com.iam.domain.Client;
import com.iam.domain.ClientRedirectUri;
import com.iam.domain.ClientScope;
import com.iam.domain.Permission;
import com.iam.domain.Tenant;
import com.iam.mapper.ClientMapper;
import com.iam.mapper.ClientRedirectUriMapper;
import com.iam.mapper.ClientScopeMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.TenantMapper;
import com.iam.oauth.OAuthService;
import com.iam.security.PlatformAdminAuthorization;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.UUID;

/**
 * 阶段 B：每个环境预置三个 client。
 * portal-web = SPA PKCE；client id {@code ai-gateway} = aud=ai RFC 8693 换票（不是独立进程）；
 * mcp-gateway = confidential，仅 RFC 8693。机器调用走租户 Agent Key，不发 client_credentials JWT。
 */
@Slf4j
@Component
@Order(100)
@RequiredArgsConstructor
public class OAuthClientBootstrap implements ApplicationRunner {

	private static final List<String> AI_SCOPES = List.of("ai.chat", "ai.workflow.invoke");
	private static final List<String> MCP_SCOPES = List.of("agent.demo.read");

	private final IamProperties iamProperties;
	private final FxiaokeProperties fxiaokeProperties;
	private final TenantMapper tenantMapper;
	private final ClientMapper clientMapper;
	private final ClientRedirectUriMapper redirectUriMapper;
	private final ClientScopeMapper clientScopeMapper;
	private final PermissionMapper permissionMapper;
	private final PasswordEncoder passwordEncoder;
	private final PostgresAdvisoryLock advisoryLock;

	@Override
	@Transactional
	public void run(ApplicationArguments args) {
		advisoryLock.lockXact(PostgresAdvisoryLock.LOCK_OAUTH_CLIENT_BOOTSTRAP);
		Tenant tenant = resolveTenant();
		if (tenant == null) {
			log.warn("OAuth client bootstrap skipped: no tenant (set IAM_OAUTH_DEFAULT_TENANT_CODE or create platform tenant)");
			return;
		}
		IamProperties.OAuthClients oauth = iamProperties.getOauth();
		ensurePublicPortal(tenant, oauth);
		ensureConfidential(tenant, oauth.getAiGatewayClientId(), "AI Gateway",
				oauth.getAiGatewayClientSecret(), AI_SCOPES);
		ensureConfidential(tenant, oauth.getMcpGatewayClientId(), "MCP Gateway",
				oauth.getMcpGatewayClientSecret(), MCP_SCOPES);
		log.info("OAuth clients ready tenant={} portal={} ai={} mcp={}",
				tenant.getCode(), oauth.getPortalClientId(), oauth.getAiGatewayClientId(), oauth.getMcpGatewayClientId());
	}

	private Tenant resolveTenant() {
		IamProperties.OAuthClients oauth = iamProperties.getOauth();
		String code = firstNonBlank(oauth.getDefaultTenantCode(), fxiaokeProperties.getDefaultTenantCode());
		if (StringUtils.hasText(code)) {
			Tenant named = tenantMapper.findByCode(code.trim());
			if (named != null && "ACTIVE".equals(named.getStatus())) {
				return named;
			}
		}
		Tenant platform = tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE);
		if (platform != null) {
			return platform;
		}
		return tenantMapper.findAll().stream()
				.filter(t -> "ACTIVE".equals(t.getStatus()))
				.findFirst()
				.orElse(null);
	}

	private void ensurePublicPortal(Tenant tenant, IamProperties.OAuthClients oauth) {
		Client client = ensureClient(tenant.getId(), oauth.getPortalClientId(), "Portal Web", "PUBLIC",
				"authorization_code,refresh_token", true, null);
		for (String uri : oauth.getPortalRedirectUris()) {
			if (!StringUtils.hasText(uri)) {
				continue;
			}
			boolean exists = redirectUriMapper.findByClientId(client.getId()).stream()
					.anyMatch(row -> uri.equals(row.getRedirectUri()));
			if (exists) {
				continue;
			}
			ClientRedirectUri row = new ClientRedirectUri();
			row.setId(UUID.randomUUID());
			row.setClientId(client.getId());
			row.setRedirectUri(uri.trim());
			redirectUriMapper.insert(row);
		}
	}

	private void ensureConfidential(Tenant tenant, String clientId, String name, String rawSecret, List<String> scopes) {
		if (!StringUtils.hasText(rawSecret)) {
			log.warn("Skip creating {} : client secret is empty (set IAM_OAUTH_*_CLIENT_SECRET)", clientId);
			return;
		}
		String grants = OAuthService.GRANT_TOKEN_EXCHANGE;
		Client client = ensureClient(tenant.getId(), clientId, name, "CONFIDENTIAL", grants, false,
				passwordEncoder.encode(rawSecret));
		for (String code : scopes) {
			Permission permission = permissionMapper.findByCode(code);
			if (permission == null) {
				log.warn("OAuth scope missing in catalog: {}", code);
				continue;
			}
			boolean exists = clientScopeMapper.findByClientId(client.getId()).stream()
					.anyMatch(row -> permission.getId().equals(row.getPermissionId()));
			if (exists) {
				continue;
			}
			ClientScope scope = new ClientScope();
			scope.setClientId(client.getId());
			scope.setPermissionId(permission.getId());
			clientScopeMapper.insert(scope);
		}
	}

	private Client ensureClient(UUID tenantId, String clientId, String name, String type, String grants,
			boolean requirePkce, String secretHash) {
		Client existing = clientMapper.findByTenantIdAndClientId(tenantId, clientId);
		if (existing != null) {
			boolean dirty = false;
			if (secretHash != null && !StringUtils.hasText(existing.getClientSecretHash())) {
				existing.setClientSecretHash(secretHash);
				dirty = true;
			}
			if (grants != null && !grants.equals(existing.getGrantTypes())) {
				existing.setGrantTypes(grants);
				dirty = true;
			}
			if (dirty) {
				clientMapper.update(existing);
			}
			return existing;
		}
		Client client = new Client();
		client.setId(UUID.randomUUID());
		client.setTenantId(tenantId);
		client.setClientId(clientId);
		client.setClientSecretHash(secretHash);
		client.setClientType(type);
		client.setName(name);
		client.setDescription("Bootstrapped " + name);
		client.setGrantTypes(grants);
		client.setRequirePkce(requirePkce);
		client.setEnabled(true);
		clientMapper.insert(client);
		return client;
	}

	private static String firstNonBlank(String a, String b) {
		if (StringUtils.hasText(a)) {
			return a;
		}
		return StringUtils.hasText(b) ? b : "";
	}
}
