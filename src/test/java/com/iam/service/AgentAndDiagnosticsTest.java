package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.TokenHashes;
import com.iam.domain.Agent;
import com.iam.domain.AgentApiKey;
import com.iam.domain.App;
import com.iam.domain.Permission;
import com.iam.domain.Tenant;
import com.iam.domain.User;
import com.iam.domain.UserAppAssignment;
import com.iam.domain.UserExternalId;
import com.iam.dto.AccessDiagnosticResponse;
import com.iam.dto.AgentApiKeyCreateRequest;
import com.iam.dto.AgentRequest;
import com.iam.dto.AgentResponse;
import com.iam.dto.GatewayScopeItem;
import com.iam.dto.TokenIntrospectResponse;
import com.iam.mapper.AgentApiKeyMapper;
import com.iam.mapper.AgentMapper;
import com.iam.mapper.AppMapper;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserExternalIdMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.PrincipalLiveCache;
import com.iam.support.AuthContextTestSupport;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentAndDiagnosticsTest {

	@Mock
	private AgentMapper agentMapper;
	@Mock
	private AgentApiKeyMapper agentApiKeyMapper;
	@Mock
	private TenantService tenantService;
	@Mock
	private TenantMapper tenantMapper;
	@Mock
	private UserMapper userMapper;
	@Mock
	private TenantMembershipMapper tenantMembershipMapper;
	@Mock
	private UserExternalIdMapper userExternalIdMapper;
	@Mock
	private AppMapper appMapper;
	@Mock
	private UserAppAssignmentMapper userAppAssignmentMapper;
	@Mock
	private RoleMapper roleMapper;
	@Mock
	private PermissionMapper permissionMapper;
	@Mock
	private UserOrgMembershipMapper userOrgMembershipMapper;
	@Mock
	private OrgUnitMapper orgUnitMapper;
	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private AuditService auditService;
	@Mock
	private AdminAuditService adminAuditService;

	private final PrincipalLiveCache principalLiveCache = new PrincipalLiveCache();

	@AfterEach
	void tearDown() {
		AuthContextTestSupport.clear();
	}

	private AgentService agentService() {
		return new AgentService(
				agentMapper, agentApiKeyMapper, tenantService, userMapper,
				tenantMembershipMapper, userExternalIdMapper, authorization,
				principalLiveCache, auditService, adminAuditService);
	}

	private AgentApiKeyService agentApiKeyService() {
		AgentApiKeyService svc = new AgentApiKeyService(
				agentApiKeyMapper, tenantMapper, userMapper,
				tenantMembershipMapper, appMapper, userAppAssignmentMapper,
				tenantService, authorization, auditService, principalLiveCache);
		ReflectionTestUtils.setField(svc, "permissionMapper", permissionMapper);
		ReflectionTestUtils.setField(svc, "agentMapper", agentMapper);
		ReflectionTestUtils.setField(svc, "adminAuditService", adminAuditService);
		return svc;
	}

	@Test
	void agentLifecycle_createConflictDisableAndDeleteGuard() {
		UUID tenantId = TestFixtures.TENANT_ID;
		UUID userId = TestFixtures.USER_ID;
		AuthContextTestSupport.bindUser(userId, List.of("tenant.admin"), tenantId);
		when(tenantService.requireTenant(tenantId)).thenReturn(TestFixtures.tenant());
		when(userMapper.findById(userId)).thenReturn(TestFixtures.activeUser());
		when(tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId))
				.thenReturn(TestFixtures.membership(tenantId, userId));

		AgentRequest req = new AgentRequest();
		req.setCode("notes-assistant");
		req.setName("Notes 助手");
		req.setDelegationMode("ON_BEHALF_OF");
		req.setActingUserId(userId);
		req.setAllowedAudiences(List.of("mcp"));
		req.setMaxScopes(List.of("agent.notes.read"));

		when(agentMapper.findByTenantIdAndCode(tenantId, "notes-assistant")).thenReturn(null);
		when(userExternalIdMapper.findByUserId(userId)).thenReturn(List.of());
		Agent inserted = new Agent();
		inserted.setId(UUID.randomUUID());
		inserted.setTenantId(tenantId);
		inserted.setCode("notes-assistant");
		inserted.setName("Notes 助手");
		inserted.setOwnerUserId(userId);
		inserted.setActingUserId(userId);
		inserted.setDelegationMode("ON_BEHALF_OF");
		inserted.setAllowedAudiences("mcp");
		inserted.setMaxScopes("agent.notes.read");
		inserted.setStatus("ACTIVE");
		when(agentMapper.findById(any())).thenReturn(inserted);

		AgentResponse created = agentService().create(tenantId, req);
		assertThat(created.getCode()).isEqualTo("notes-assistant");
		assertThat(created.getMaxScopes()).containsExactly("agent.notes.read");

		when(agentMapper.findByTenantIdAndCode(tenantId, "notes-assistant")).thenReturn(inserted);
		assertThatThrownBy(() -> agentService().create(tenantId, req))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("already exists");

		Agent disabled = new Agent();
		disabled.setId(inserted.getId());
		disabled.setTenantId(tenantId);
		disabled.setCode("notes-assistant");
		disabled.setName("Notes 助手");
		disabled.setStatus("DISABLED");
		disabled.setDelegationMode("ON_BEHALF_OF");
		disabled.setAllowedAudiences("mcp");
		when(agentMapper.findById(inserted.getId())).thenReturn(inserted, disabled);
		when(agentApiKeyMapper.findByAgentId(inserted.getId())).thenReturn(List.of());

		AgentResponse disabledResp = agentService().updateStatus(tenantId, inserted.getId(), "DISABLED");
		assertThat(disabledResp.getStatus()).isEqualTo("DISABLED");
		verify(agentApiKeyMapper).revokeByAgentId(eq(inserted.getId()), any());

		AgentApiKey historicalKey = new AgentApiKey();
		historicalKey.setId(UUID.randomUUID());
		historicalKey.setEnabled(false);
		when(agentMapper.findById(inserted.getId())).thenReturn(disabled);
		when(agentApiKeyMapper.findByAgentId(inserted.getId())).thenReturn(List.of(historicalKey));
		assertThatThrownBy(() -> agentService().delete(tenantId, inserted.getId()))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("历史签发密钥记录");
	}

	@Test
	void agentApiKey_dynamicCatalogAndMaxScopesCapAndDisabledAgentIntrospect() {
		UUID tenantId = TestFixtures.TENANT_ID;
		UUID userId = TestFixtures.USER_ID;
		UUID agentId = UUID.randomUUID();

		Agent agent = new Agent();
		agent.setId(agentId);
		agent.setTenantId(tenantId);
		agent.setCode("notes-bot");
		agent.setName("Notes Bot");
		agent.setDelegationMode("ON_BEHALF_OF");
		agent.setActingUserId(userId);
		agent.setAllowedAudiences("mcp");
		agent.setMaxScopes("agent.notes.read");
		agent.setStatus("ACTIVE");

		Permission notesRead = new Permission();
		notesRead.setId(UUID.randomUUID());
		notesRead.setCode("agent.notes.read");
		notesRead.setKind("SCOPE");
		notesRead.setGatewayAudience("mcp");
		notesRead.setAppCode("notes");
		notesRead.setAutoGrantOnAppAccess(true);
		notesRead.setPrivilegedMachineOnly(false);
		notesRead.setRiskLevel("LOW");

		Permission deskWrite = new Permission();
		deskWrite.setId(UUID.randomUUID());
		deskWrite.setCode("agent.desk.commit");
		deskWrite.setKind("SCOPE");
		deskWrite.setGatewayAudience("mcp");
		deskWrite.setAppCode("desk");
		deskWrite.setAutoGrantOnAppAccess(false);
		deskWrite.setPrivilegedMachineOnly(false);
		deskWrite.setRiskLevel("HIGH");

		App notesApp = new App();
		notesApp.setId(UUID.randomUUID());
		notesApp.setTenantId(tenantId);
		notesApp.setCode("notes");
		notesApp.setEnabled(true);

		when(tenantService.requireTenant(tenantId)).thenReturn(TestFixtures.tenant());
		when(agentMapper.findById(agentId)).thenReturn(agent);
		when(permissionMapper.findGatewayScopes()).thenReturn(List.of(notesRead, deskWrite));
		when(appMapper.findByTenantIdAndCode(tenantId, "notes")).thenReturn(notesApp);
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(tenantId, userId, notesApp.getId()))
				.thenReturn(new UserAppAssignment());

		AgentApiKeyService svc = agentApiKeyService();
		List<GatewayScopeItem> catalog = svc.listScopeCatalog(tenantId, "mcp", null, agentId);
		assertThat(catalog).hasSize(2);
		assertThat(catalog.get(0).getCode()).isEqualTo("agent.notes.read");
		assertThat(catalog.get(0).isEntitled()).isTrue();
		assertThat(catalog.get(1).getCode()).isEqualTo("agent.desk.commit");
		assertThat(catalog.get(1).isEntitled()).isFalse();

		AgentApiKeyCreateRequest forbiddenReq = new AgentApiKeyCreateRequest();
		forbiddenReq.setName("too-broad");
		forbiddenReq.setAudience("mcp");
		forbiddenReq.setAgentId(agentId);
		forbiddenReq.setScopes(List.of("agent.desk.commit"));

		assertThatThrownBy(() -> svc.create(tenantId, forbiddenReq))
				.isInstanceOf(BusinessException.class);

		// Disabled agent causes key introspect to return inactive
		String rawKey = "sk_live_disabled_test";
		AgentApiKey key = new AgentApiKey();
		key.setId(UUID.randomUUID());
		key.setTenantId(tenantId);
		key.setAgentId(agentId);
		key.setUserId(userId);
		key.setAudience("mcp");
		key.setScopes("agent.notes.read");
		key.setEnabled(true);
		key.setKeyHash(TokenHashes.sha256Hex(rawKey));
		key.setExpiresAt(OffsetDateTime.now().plusDays(1));
		agent.setStatus("DISABLED");
		when(agentApiKeyMapper.findByKeyHash(key.getKeyHash())).thenReturn(key);
		when(tenantMapper.findById(tenantId)).thenReturn(TestFixtures.tenant());

		TokenIntrospectResponse introspect = svc.introspect(rawKey);
		assertThat(introspect.isActive()).isFalse();

		// Active agent whose allowedAudiences narrowed away from mcp must also return inactive
		agent.setStatus("ACTIVE");
		agent.setAllowedAudiences("ai");
		principalLiveCache.invalidateAgent(agentId);
		assertThat(svc.introspect(rawKey).isActive()).isFalse();

		// When allowedAudiences matches mcp and user is active, introspect succeeds with actorSubject
		agent.setAllowedAudiences("mcp");
		principalLiveCache.invalidateAgent(agentId);
		when(userMapper.findById(userId)).thenReturn(TestFixtures.activeUser());
		when(tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId))
				.thenReturn(TestFixtures.membership(tenantId, userId));
		TokenIntrospectResponse activeResp = svc.introspect(rawKey);
		assertThat(activeResp.isActive()).isTrue();
		assertThat(activeResp.getAgentCode()).isEqualTo("notes-bot");
		assertThat(activeResp.getActorSubject()).isEqualTo("agent:notes-bot");

		// Repeated introspect hits PrincipalLiveCache for agent, gatewayScopes, and product access
		org.mockito.Mockito.clearInvocations(appMapper, userAppAssignmentMapper, permissionMapper);
		assertThat(svc.introspect(rawKey).isActive()).isTrue();
		verify(permissionMapper, org.mockito.Mockito.never()).findGatewayScopes();
		verify(appMapper, org.mockito.Mockito.never()).findByTenantIdAndCode(tenantId, "notes");
		verify(userAppAssignmentMapper, org.mockito.Mockito.never())
				.findByTenantIdAndUserIdAndAppId(tenantId, userId, notesApp.getId());
	}

	@Test
	void agentService_enforcesActingUserConsistencyByMode() {
		UUID tenantId = TestFixtures.TENANT_ID;
		when(tenantService.requireTenant(tenantId)).thenReturn(TestFixtures.tenant());

		AgentRequest missingActing = new AgentRequest();
		missingActing.setCode("obo-no-user");
		missingActing.setName("OBO Agent");
		missingActing.setDelegationMode("ON_BEHALF_OF");
		when(agentMapper.findByTenantIdAndCode(tenantId, "obo-no-user")).thenReturn(null);

		assertThatThrownBy(() -> agentService().create(tenantId, missingActing))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("ON_BEHALF_OF");
	}

	@Test
	void diagnostics_flagsMissingExternalIdForMcpThenPassesWhenBound() {
		UUID tenantId = TestFixtures.TENANT_ID;
		UUID userId = TestFixtures.USER_ID;
		UUID agentId = UUID.randomUUID();
		Tenant tenant = TestFixtures.tenant();
		User user = TestFixtures.activeUser();
		Agent agent = new Agent();
		agent.setId(agentId);
		agent.setTenantId(tenantId);
		agent.setCode("notes-bot");
		agent.setStatus("ACTIVE");
		agent.setDelegationMode("ON_BEHALF_OF");
		agent.setActingUserId(userId);
		agent.setAllowedAudiences("mcp");

		App notesApp = new App();
		notesApp.setId(UUID.randomUUID());
		notesApp.setTenantId(tenantId);
		notesApp.setCode("notes");
		notesApp.setEnabled(true);

		Permission notesRead = new Permission();
		notesRead.setId(UUID.randomUUID());
		notesRead.setCode("agent.notes.read");
		notesRead.setKind("SCOPE");
		notesRead.setGatewayAudience("mcp");
		notesRead.setAppCode("notes");
		notesRead.setAutoGrantOnAppAccess(true);

		when(tenantMapper.findById(tenantId)).thenReturn(tenant);
		when(tenantService.requireTenant(tenantId)).thenReturn(tenant);
		when(agentMapper.findById(agentId)).thenReturn(agent);
		when(userMapper.findById(userId)).thenReturn(user);
		when(tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId))
				.thenReturn(TestFixtures.membership(tenantId, userId));
		when(appMapper.findByTenantId(tenantId)).thenReturn(List.of(notesApp));
		when(appMapper.findByTenantIdAndCode(tenantId, "notes")).thenReturn(notesApp);
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(tenantId, userId, notesApp.getId()))
				.thenReturn(new UserAppAssignment());
		when(permissionMapper.findGatewayScopes()).thenReturn(List.of(notesRead));
		when(agentApiKeyMapper.findByAgentId(agentId)).thenReturn(List.of());

		AgentApiKeyService keyService = agentApiKeyService();
		AccessDiagnosticService diagService = new AccessDiagnosticService(
				authorization, tenantMapper, agentMapper, agentApiKeyMapper,
				userMapper, tenantMembershipMapper, appMapper,
				userAppAssignmentMapper, userExternalIdMapper, keyService);

		when(userExternalIdMapper.findByUserId(userId)).thenReturn(List.of());
		AccessDiagnosticResponse missing = diagService.diagnoseAgentAccess(tenantId, agentId, null, "mcp");
		assertThat(missing.isReady()).isFalse();
		assertThat(missing.getEntitledScopes()).contains("agent.notes.read");
		assertThat(missing.getChecks()).anySatisfy(c -> {
			assertThat(c.getCode()).isEqualTo("app_notes");
			assertThat(c.isPassed()).isFalse();
		});

		UserExternalId ext = new UserExternalId();
		ext.setTenantId(tenantId);
		ext.setUserId(userId);
		ext.setSystem("notes");
		ext.setExternalId("fs-123");
		when(userExternalIdMapper.findByUserId(userId)).thenReturn(List.of(ext));
		AccessDiagnosticResponse ready = diagService.diagnoseAgentAccess(tenantId, agentId, null, "mcp");
		assertThat(ready.isReady()).isTrue();
		assertThat(ready.getExternalSystemsBound()).containsExactly("notes");
	}
}
