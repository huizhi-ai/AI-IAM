package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.TokenHashes;
import com.iam.domain.AgentApiKey;
import com.iam.domain.App;
import com.iam.domain.Tenant;
import com.iam.domain.User;
import com.iam.dto.AgentApiKeyCreateRequest;
import com.iam.dto.TokenIntrospectResponse;
import com.iam.mapper.AgentApiKeyMapper;
import com.iam.mapper.AppMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.PrincipalLiveCache;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentApiKeyServiceTest {

	@Mock
	private AgentApiKeyMapper agentApiKeyMapper;
	@Mock
	private TenantMapper tenantMapper;
	@Mock
	private UserMapper userMapper;
	@Mock
	private TenantMembershipMapper tenantMembershipMapper;
	@Mock
	private AppMapper appMapper;
	@Mock
	private UserAppAssignmentMapper userAppAssignmentMapper;
	@Mock
	private TenantService tenantService;
	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private AuditService auditService;
	@Spy
	private PrincipalLiveCache principalLiveCache = new PrincipalLiveCache();

	@InjectMocks
	private AgentApiKeyService service;

	@Test
	void create_returnsPlaintextOnceAndStoresHash() {
		when(tenantService.requireTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(agentApiKeyMapper.countActiveByTenantId(TestFixtures.TENANT_ID)).thenReturn(0);
		when(appMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "demo")).thenReturn(enabledApp("demo"));
		when(agentApiKeyMapper.insert(any())).thenReturn(1);
		when(agentApiKeyMapper.findById(any())).thenAnswer(invocation -> {
			AgentApiKey stored = new AgentApiKey();
			stored.setId(invocation.getArgument(0));
			stored.setTenantId(TestFixtures.TENANT_ID);
			stored.setName("demo-agent");
			stored.setAudience("mcp");
			stored.setScopes("agent.demo.read");
			stored.setEnabled(true);
			stored.setKeyPrefix("sk_live_");
			return stored;
		});
		AgentApiKeyCreateRequest request = new AgentApiKeyCreateRequest();
		request.setName("demo-agent");
		request.setAudience("mcp");
		request.setScopes(List.of("agent.demo.read"));

		var response = service.create(TestFixtures.TENANT_ID, request);

		assertThat(response.getApiKey()).startsWith(AgentApiKeyService.PREFIX);
		ArgumentCaptor<AgentApiKey> captor = ArgumentCaptor.forClass(AgentApiKey.class);
		verify(agentApiKeyMapper).insert(captor.capture());
		assertThat(captor.getValue().getKeyHash()).isEqualTo(TokenHashes.sha256Hex(response.getApiKey()));
	}

	@Test
	void create_rejectsUnknownAudienceAndUnknownScope() {
		when(tenantService.requireTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		AgentApiKeyCreateRequest unknown = new AgentApiKeyCreateRequest();
		unknown.setName("other");
		unknown.setAudience("other");
		assertThatThrownBy(() -> service.create(TestFixtures.TENANT_ID, unknown))
				.hasMessageContaining("ai or mcp");

		AgentApiKeyCreateRequest badScope = new AgentApiKeyCreateRequest();
		badScope.setName("notes");
		badScope.setAudience("mcp");
		badScope.setScopes(List.of("desk.room.write"));
		assertThatThrownBy(() -> service.create(TestFixtures.TENANT_ID, badScope))
				.hasMessageContaining("No entitled");
	}

	@Test
	void create_rejectsProposeScopeWhenDemoAppIsMissing() {
		when(tenantService.requireTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(agentApiKeyMapper.countActiveByTenantId(TestFixtures.TENANT_ID)).thenReturn(0);
		when(appMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "demo")).thenReturn(null);
		AgentApiKeyCreateRequest request = new AgentApiKeyCreateRequest();
		request.setName("demo");
		request.setAudience("mcp");
		request.setScopes(List.of("agent.demo.propose"));
		assertThatThrownBy(() -> service.create(TestFixtures.TENANT_ID, request))
				.hasMessageContaining("No entitled");
	}

	@Test
	void create_rejectsWorkflowInvokeForTenantAdmin() {
		when(tenantService.requireTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(agentApiKeyMapper.countActiveByTenantId(TestFixtures.TENANT_ID)).thenReturn(0);
		when(authorization.isPlatformAdmin()).thenReturn(false);
		AgentApiKeyCreateRequest request = new AgentApiKeyCreateRequest();
		request.setName("workflow");
		request.setAudience("ai");
		request.setScopes(List.of("ai.workflow.invoke"));
		assertThatThrownBy(() -> service.create(TestFixtures.TENANT_ID, request))
				.hasMessageContaining("not entitled");
	}

	@Test
	void list_loadsUserLabelsInOneQuery() {
		AgentApiKey first = storedKey(AgentApiKeyService.PREFIX + "one");
		first.setUserId(TestFixtures.USER_ID);
		AgentApiKey second = storedKey(AgentApiKeyService.PREFIX + "two");
		second.setUserId(TestFixtures.USER_ID);
		when(tenantService.requireTenant(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(agentApiKeyMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(List.of(first, second));
		when(userMapper.findByIds(List.of(TestFixtures.USER_ID))).thenReturn(List.of(TestFixtures.activeUser()));

		var rows = service.list(TestFixtures.TENANT_ID);

		assertThat(rows).hasSize(2);
		assertThat(rows.get(0).getUserDisplayName()).isEqualTo("Test User");
		verify(userMapper, times(1)).findByIds(List.of(TestFixtures.USER_ID));
		verify(userMapper, org.mockito.Mockito.never()).findById(TestFixtures.USER_ID);
	}

	@Test
	void introspect_activeWhenTenantAndKeyValid() {
		String plaintext = AgentApiKeyService.PREFIX + "testkey";
		AgentApiKey row = storedKey(plaintext);
		when(agentApiKeyMapper.findByKeyHash(TokenHashes.sha256Hex(plaintext))).thenReturn(row);
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(activeTenant());
		when(appMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "demo")).thenReturn(enabledApp("demo"));

		TokenIntrospectResponse response = service.introspect(plaintext);

		assertThat(response.isActive()).isTrue();
		assertThat(response.getAud()).isEqualTo("mcp");
		assertThat(response.getUserId()).isEqualTo(row.getId());
		service.introspect(plaintext);
		verify(agentApiKeyMapper, times(1)).touchLastUsed(any(), any());
		verify(appMapper, times(1)).findByTenantIdAndCode(TestFixtures.TENANT_ID, "demo");
		verify(agentApiKeyMapper, times(2)).findByKeyHash(TokenHashes.sha256Hex(plaintext));
	}

	@Test
	void introspect_dropsScopeWhenAppIsRemoved() {
		String plaintext = AgentApiKeyService.PREFIX + "mixed";
		AgentApiKey row = storedKey(plaintext);
		row.setScopes("agent.demo.read agent.notes.propose");
		when(agentApiKeyMapper.findByKeyHash(TokenHashes.sha256Hex(plaintext))).thenReturn(row);
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(activeTenant());
		when(appMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "demo")).thenReturn(enabledApp("demo"));
		when(appMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "notes")).thenReturn(null);

		TokenIntrospectResponse response = service.introspect(plaintext);
		assertThat(response.isActive()).isTrue();
		assertThat(response.getScope()).containsExactly("agent.demo.read");
	}

	@Test
	void introspect_inactiveWhenNoLiveProductScopeLeft() {
		String plaintext = AgentApiKeyService.PREFIX + "desk-only";
		AgentApiKey row = storedKey(plaintext);
		row.setScopes("agent.desk.propose");
		when(agentApiKeyMapper.findByKeyHash(TokenHashes.sha256Hex(plaintext))).thenReturn(row);
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(activeTenant());
		when(appMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "desk")).thenReturn(null);

		assertThat(service.introspect(plaintext).isActive()).isFalse();
	}

	@Test
	void introspect_inactiveAfterRevokeOrWrongPrefix() {
		assertThat(service.introspect("jwt.not.a.key").isActive()).isFalse();
		String plaintext = AgentApiKeyService.PREFIX + "gone";
		AgentApiKey row = storedKey(plaintext);
		row.setRevokedAt(java.time.OffsetDateTime.now());
		when(agentApiKeyMapper.findByKeyHash(TokenHashes.sha256Hex(plaintext))).thenReturn(row);
		assertThat(service.introspect(plaintext).isActive()).isFalse();
	}

	@Test
	void introspect_checksBoundUserStillActive() {
		String plaintext = AgentApiKeyService.PREFIX + "userbound";
		AgentApiKey row = storedKey(plaintext);
		row.setUserId(TestFixtures.USER_ID);
		when(agentApiKeyMapper.findByKeyHash(TokenHashes.sha256Hex(plaintext))).thenReturn(row);
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(activeTenant());
		User disabled = TestFixtures.activeUser();
		disabled.setStatus("DISABLED");
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(disabled);
		assertThat(service.introspect(plaintext).isActive()).isFalse();
	}

	private static App enabledApp(String code) {
		App app = new App();
		app.setId(UUID.randomUUID());
		app.setCode(code);
		app.setEnabled(true);
		return app;
	}

	private static AgentApiKey storedKey(String plaintext) {
		AgentApiKey row = new AgentApiKey();
		row.setId(UUID.randomUUID());
		row.setTenantId(TestFixtures.TENANT_ID);
		row.setName("k");
		row.setKeyHash(TokenHashes.sha256Hex(plaintext));
		row.setAudience("mcp");
		row.setScopes("agent.demo.read");
		row.setEnabled(true);
		return row;
	}

	private static Tenant activeTenant() {
		Tenant tenant = TestFixtures.tenant();
		tenant.setStatus("ACTIVE");
		return tenant;
	}
}
