package com.iam.bootstrap;

import com.iam.config.FxiaokeProperties;
import com.iam.config.IamProperties;
import com.iam.config.PostgresAdvisoryLock;
import com.iam.domain.Client;
import com.iam.domain.Permission;
import com.iam.domain.Tenant;
import com.iam.mapper.ClientMapper;
import com.iam.mapper.ClientRedirectUriMapper;
import com.iam.mapper.ClientScopeMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.TenantMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OAuthClientBootstrapTest {

	@Mock
	private IamProperties iamProperties;
	@Mock
	private FxiaokeProperties fxiaokeProperties;
	@Mock
	private TenantMapper tenantMapper;
	@Mock
	private ClientMapper clientMapper;
	@Mock
	private ClientRedirectUriMapper redirectUriMapper;
	@Mock
	private ClientScopeMapper clientScopeMapper;
	@Mock
	private PermissionMapper permissionMapper;
	@Mock
	private PasswordEncoder passwordEncoder;
	@Mock
	private PostgresAdvisoryLock advisoryLock;

	private OAuthClientBootstrap bootstrap;

	@BeforeEach
	void setUp() {
		bootstrap = new OAuthClientBootstrap(
				iamProperties, fxiaokeProperties, tenantMapper, clientMapper,
				redirectUriMapper, clientScopeMapper, permissionMapper, passwordEncoder, advisoryLock);
	}

	@Test
	void run_skipsWhenNoActiveTenantFound() {
		IamProperties.OAuthClients oauth = new IamProperties.OAuthClients();
		when(iamProperties.getOauth()).thenReturn(oauth);
		when(tenantMapper.findAll()).thenReturn(List.of());

		bootstrap.run(new DefaultApplicationArguments());

		verify(advisoryLock).lockXact(PostgresAdvisoryLock.LOCK_OAUTH_CLIENT_BOOTSTRAP);
		verify(clientMapper, never()).insert(any());
	}

	@Test
	void run_createsPortalAiAndMcpClientsWithRedirectUriAndScopes() {
		Tenant tenant = new Tenant();
		tenant.setId(UUID.randomUUID());
		tenant.setCode("demo");
		tenant.setStatus("ACTIVE");

		IamProperties.OAuthClients oauth = new IamProperties.OAuthClients();
		oauth.setDefaultTenantCode("demo");
		oauth.setPortalClientId("portal-web");
		oauth.setPortalRedirectUris(List.of("http://localhost:8011/oauth/callback"));
		oauth.setAiGatewayClientId("ai-gateway");
		oauth.setAiGatewayClientSecret("ai-secret");
		oauth.setMcpGatewayClientId("mcp-gateway");
		oauth.setMcpGatewayClientSecret("mcp-secret");

		when(iamProperties.getOauth()).thenReturn(oauth);
		when(tenantMapper.findByCode("demo")).thenReturn(tenant);
		when(clientMapper.findByTenantIdAndClientId(any(), any())).thenReturn(null);
		when(redirectUriMapper.findByClientId(any())).thenReturn(List.of());
		when(clientScopeMapper.findByClientId(any())).thenReturn(List.of());
		when(passwordEncoder.encode(any())).thenReturn("hashed");
		when(permissionMapper.findByCode(any())).thenAnswer(inv -> {
			Permission p = new Permission();
			p.setId(UUID.randomUUID());
			p.setCode(inv.getArgument(0));
			return p;
		});

		bootstrap.run(new DefaultApplicationArguments());

		verify(clientMapper, times(3)).insert(any(Client.class));
		verify(redirectUriMapper).insert(any());
		verify(clientScopeMapper, times(3)).insert(any());
	}
}
