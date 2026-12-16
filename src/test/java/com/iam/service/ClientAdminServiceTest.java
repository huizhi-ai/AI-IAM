package com.iam.service;

import com.iam.domain.App;
import com.iam.domain.Client;
import com.iam.domain.Permission;
import com.iam.dto.ClientCreateRequest;
import com.iam.dto.ClientUpdateRequest;
import com.iam.mapper.AppMapper;
import com.iam.mapper.ClientMapper;
import com.iam.mapper.ClientRedirectUriMapper;
import com.iam.mapper.ClientScopeMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ClientAdminServiceTest {

	private static final UUID CLIENT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
	private static final UUID APP_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

	@Mock
	private ClientMapper clientMapper;
	@Mock
	private ClientRedirectUriMapper redirectUriMapper;
	@Mock
	private ClientScopeMapper clientScopeMapper;
	@Mock
	private PermissionMapper permissionMapper;
	@Mock
	private AppMapper appMapper;
	@Mock
	private AppAdminService appAdminService;
	@Mock
	private TenantService tenantService;
	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private PasswordEncoder passwordEncoder;
	@Mock
	private AdminAuditService adminAuditService;

	@InjectMocks
	private ClientAdminService clientAdminService;

	@Test
	void list_returnsClientsForTenant() {
		Client client = sampleClient();
		when(clientMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(List.of(client));
		stubToResponseLookups(client);

		assertThat(clientAdminService.list(TestFixtures.TENANT_ID)).hasSize(1);
		verify(authorization).requireTenantAccess(TestFixtures.TENANT_ID);
		verify(tenantService).requireTenant(TestFixtures.TENANT_ID);
	}

	@Test
	void list_returnsEmptyWhenNoClients() {
		when(clientMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(List.of());

		assertThat(clientAdminService.list(TestFixtures.TENANT_ID)).isEmpty();
	}

	@Test
	void create_rejectsDuplicateClientId() {
		ClientCreateRequest request = baseCreateRequest();
		when(clientMapper.findByTenantIdAndClientId(TestFixtures.TENANT_ID, "web-app")).thenReturn(new Client());

		assertThatThrownBy(() -> clientAdminService.create(TestFixtures.TENANT_ID, request))
				.hasMessage("clientId already exists");
		verify(clientMapper, never()).insert(any());
	}

	@Test
	void create_insertsClientWithRedirectUrisAndScopes() {
		ClientCreateRequest request = baseCreateRequest();
		request.setRedirectUris(List.of("https://app.example/callback"));
		request.setScopeCodes(List.of("openid"));
		Client created = sampleClient();
		Permission permission = TestFixtures.permission("openid");
		stubCreateApp();
		when(clientMapper.findByTenantIdAndClientId(TestFixtures.TENANT_ID, "web-app")).thenReturn(null);
		when(clientMapper.findById(any())).thenReturn(created);
		when(permissionMapper.findByCode("openid")).thenReturn(permission);
		stubToResponseLookups(created, List.of(permission));

		assertThat(clientAdminService.create(TestFixtures.TENANT_ID, request).getClientId()).isEqualTo("web-app");
		verify(clientMapper).insert(any(Client.class));
		verify(redirectUriMapper).insert(any());
		verify(clientScopeMapper).insert(any());
		verify(authorization).requireTenantAccess(TestFixtures.TENANT_ID);
		verify(tenantService).requireTenant(TestFixtures.TENANT_ID);
	}

	@Test
	void create_encodesClientSecretWhenProvided() {
		ClientCreateRequest request = baseCreateRequest();
		request.setClientSecret("plain-secret");
		stubCreateApp();
		when(clientMapper.findByTenantIdAndClientId(TestFixtures.TENANT_ID, "web-app")).thenReturn(null);
		when(passwordEncoder.encode("plain-secret")).thenReturn("hashed-secret");
		Client created = sampleClient();
		when(clientMapper.findById(any())).thenReturn(created);
		stubToResponseLookups(created);

		clientAdminService.create(TestFixtures.TENANT_ID, request);

		ArgumentCaptor<Client> captor = ArgumentCaptor.forClass(Client.class);
		verify(clientMapper).insert(captor.capture());
		assertThat(captor.getValue().getClientSecretHash()).isEqualTo("hashed-secret");
		verify(passwordEncoder).encode("plain-secret");
	}

	@Test
	void create_appliesDefaultRequirePkceAndEnabled() {
		ClientCreateRequest request = baseCreateRequest();
		stubCreateApp();
		when(clientMapper.findByTenantIdAndClientId(TestFixtures.TENANT_ID, "web-app")).thenReturn(null);
		Client created = sampleClient();
		when(clientMapper.findById(any())).thenReturn(created);
		stubToResponseLookups(created);

		clientAdminService.create(TestFixtures.TENANT_ID, request);

		ArgumentCaptor<Client> captor = ArgumentCaptor.forClass(Client.class);
		verify(clientMapper).insert(captor.capture());
		assertThat(captor.getValue().getRequirePkce()).isFalse();
		assertThat(captor.getValue().getEnabled()).isTrue();
	}

	@Test
	void create_skipsBlankRedirectUris() {
		ClientCreateRequest request = baseCreateRequest();
		request.setRedirectUris(List.of("  ", "https://app.example/callback"));
		stubCreateApp();
		when(clientMapper.findByTenantIdAndClientId(TestFixtures.TENANT_ID, "web-app")).thenReturn(null);
		Client created = sampleClient();
		when(clientMapper.findById(any())).thenReturn(created);
		stubToResponseLookups(created);

		clientAdminService.create(TestFixtures.TENANT_ID, request);

		verify(redirectUriMapper).deleteByClientId(any());
		verify(redirectUriMapper).insert(any());
	}

	@Test
	void create_withoutScopeCodes_doesNotInsertScopes() {
		ClientCreateRequest request = baseCreateRequest();
		stubCreateApp();
		when(clientMapper.findByTenantIdAndClientId(TestFixtures.TENANT_ID, "web-app")).thenReturn(null);
		Client created = sampleClient();
		when(clientMapper.findById(any())).thenReturn(created);
		stubToResponseLookups(created);

		clientAdminService.create(TestFixtures.TENANT_ID, request);

		verify(clientScopeMapper).deleteByClientId(any());
		verify(clientScopeMapper, never()).insert(any());
	}

	@Test
	void create_throwsWhenScopeMissing() {
		ClientCreateRequest request = baseCreateRequest();
		request.setScopeCodes(List.of("missing"));
		stubCreateApp();
		when(clientMapper.findByTenantIdAndClientId(TestFixtures.TENANT_ID, "web-app")).thenReturn(null);
		when(permissionMapper.findByCode("missing")).thenReturn(null);

		assertThatThrownBy(() -> clientAdminService.create(TestFixtures.TENANT_ID, request))
				.hasMessage("Permission/scope not found: missing");
	}

	@Test
	void update_updatesClientFields() {
		Client existing = sampleClient();
		ClientUpdateRequest request = new ClientUpdateRequest();
		request.setName("Updated App");
		request.setEnabled(false);
		request.setRequirePkce(true);
		when(clientMapper.findById(CLIENT_ID)).thenReturn(existing);
		stubToResponseLookups(existing);

		clientAdminService.update(TestFixtures.TENANT_ID, CLIENT_ID, request);

		ArgumentCaptor<Client> captor = ArgumentCaptor.forClass(Client.class);
		verify(clientMapper).update(captor.capture());
		assertThat(captor.getValue().getName()).isEqualTo("Updated App");
		assertThat(captor.getValue().getEnabled()).isFalse();
		assertThat(captor.getValue().getRequirePkce()).isTrue();
		verify(authorization).requireTenantAccess(TestFixtures.TENANT_ID);
	}

	@Test
	void update_replacesRedirectUrisAndScopes() {
		Client existing = sampleClient();
		ClientUpdateRequest request = new ClientUpdateRequest();
		request.setRedirectUris(List.of("https://new.example/callback"));
		request.setScopeCodes(List.of("openid"));
		Permission permission = TestFixtures.permission("openid");
		when(clientMapper.findById(CLIENT_ID)).thenReturn(existing);
		when(permissionMapper.findByCode("openid")).thenReturn(permission);
		stubToResponseLookups(existing, List.of(permission));

		clientAdminService.update(TestFixtures.TENANT_ID, CLIENT_ID, request);

		verify(redirectUriMapper).deleteByClientId(CLIENT_ID);
		verify(redirectUriMapper).insert(any());
		verify(clientScopeMapper).deleteByClientId(CLIENT_ID);
		verify(clientScopeMapper).insert(any());
	}

	@Test
	void update_skipsRedirectAndScopeReplacementWhenNull() {
		Client existing = sampleClient();
		ClientUpdateRequest request = new ClientUpdateRequest();
		request.setName("Updated App");
		when(clientMapper.findById(CLIENT_ID)).thenReturn(existing);
		stubToResponseLookups(existing);

		clientAdminService.update(TestFixtures.TENANT_ID, CLIENT_ID, request);

		verify(redirectUriMapper, never()).deleteByClientId(any());
		verify(clientScopeMapper, never()).deleteByClientId(any());
	}

	@Test
	void update_encodesClientSecretWhenProvided() {
		Client existing = sampleClient();
		ClientUpdateRequest request = new ClientUpdateRequest();
		request.setClientSecret("new-secret");
		when(clientMapper.findById(CLIENT_ID)).thenReturn(existing);
		when(passwordEncoder.encode("new-secret")).thenReturn("new-hash");
		stubToResponseLookups(existing);

		clientAdminService.update(TestFixtures.TENANT_ID, CLIENT_ID, request);

		ArgumentCaptor<Client> captor = ArgumentCaptor.forClass(Client.class);
		verify(clientMapper).update(captor.capture());
		assertThat(captor.getValue().getClientSecretHash()).isEqualTo("new-hash");
	}

	@Test
	void update_throwsWhenClientNotFound() {
		when(clientMapper.findById(CLIENT_ID)).thenReturn(null);

		assertThatThrownBy(() -> clientAdminService.update(
				TestFixtures.TENANT_ID, CLIENT_ID, new ClientUpdateRequest()))
				.hasMessage("Client not found");
	}

	@Test
	void update_throwsWhenClientInDifferentTenant() {
		Client existing = sampleClient();
		existing.setTenantId(UUID.randomUUID());
		when(clientMapper.findById(CLIENT_ID)).thenReturn(existing);

		assertThatThrownBy(() -> clientAdminService.update(
				TestFixtures.TENANT_ID, CLIENT_ID, new ClientUpdateRequest()))
				.hasMessage("Client not found");
	}

	private static ClientCreateRequest baseCreateRequest() {
		ClientCreateRequest request = new ClientCreateRequest();
		request.setAppId(APP_ID);
		request.setClientId("web-app");
		request.setClientType("PUBLIC");
		request.setName("Web App");
		request.setGrantTypes("authorization_code");
		return request;
	}

	private static Client sampleClient() {
		Client client = new Client();
		client.setId(CLIENT_ID);
		client.setTenantId(TestFixtures.TENANT_ID);
		client.setAppId(APP_ID);
		client.setClientId("web-app");
		client.setClientType("PUBLIC");
		client.setName("Web App");
		client.setGrantTypes("authorization_code");
		client.setRequirePkce(false);
		client.setEnabled(true);
		return client;
	}

	private static App sampleApp() {
		App app = new App();
		app.setId(APP_ID);
		app.setTenantId(TestFixtures.TENANT_ID);
		app.setCode("desk");
		app.setName("Desk");
		app.setEnabled(true);
		return app;
	}

	private void stubCreateApp() {
		when(appAdminService.requireAppInTenant(APP_ID, TestFixtures.TENANT_ID)).thenReturn(sampleApp());
	}

	private void stubToResponseLookups(Client client) {
		stubToResponseLookups(client, List.of());
	}

	private void stubToResponseLookups(Client client, List<Permission> permissions) {
		when(appMapper.findById(APP_ID)).thenReturn(sampleApp());
		when(redirectUriMapper.findByClientId(client.getId())).thenReturn(List.of());
		when(permissionMapper.findByClientId(client.getId())).thenReturn(permissions);
	}
}
