package com.iam.bootstrap;

import com.iam.config.IamProperties;
import com.iam.config.PostgresAdvisoryLock;
import com.iam.domain.Credential;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserRole;
import com.iam.domain.UserTypes;
import com.iam.mapper.CredentialMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserRoleMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.service.AdminAuditService;
import com.iam.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SystemAdminBootstrapTest {

	/** 明显的假密码，只用于测试。 */
	private static final String FAKE_PASSWORD = "Fake-Test-Pass-0000";

	@Mock
	private IamProperties iamProperties;
	@Mock
	private TenantMapper tenantMapper;
	@Mock
	private RoleMapper roleMapper;
	@Mock
	private UserMapper userMapper;
	@Mock
	private TenantMembershipMapper tenantMembershipMapper;
	@Mock
	private UserRoleMapper userRoleMapper;
	@Mock
	private CredentialMapper credentialMapper;
	@Mock
	private PasswordEncoder passwordEncoder;
	@Mock
	private PostgresAdvisoryLock advisoryLock;
	@Mock
	private AdminAuditService adminAuditService;

	@InjectMocks
	private SystemAdminBootstrap bootstrap;

	private IamProperties.SystemAdmin config;
	private Tenant platform;
	private Role platformAdmin;

	@BeforeEach
	void setUp() {
		config = new IamProperties.SystemAdmin();
		org.mockito.Mockito.lenient().when(iamProperties.getSystemAdmin()).thenReturn(config);
		platform = new Tenant();
		platform.setId(UUID.randomUUID());
		platform.setCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE);
		platform.setStatus("ACTIVE");
		platformAdmin = new Role();
		platformAdmin.setId(UUID.randomUUID());
		platformAdmin.setTenantId(platform.getId());
		platformAdmin.setCode(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN);
	}

	private void run() throws Exception {
		bootstrap.run(new DefaultApplicationArguments(new String[0]));
	}

	private void stubPlatform() {
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(platform);
		when(roleMapper.findByTenantIdAndCode(platform.getId(), PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN))
				.thenReturn(platformAdmin);
	}

	private User existingSystemAdmin() {
		User user = new User();
		user.setId(UUID.randomUUID());
		user.setUsername("iam-admin");
		user.setDisplayName("超级管理员");
		user.setStatus("ACTIVE");
		user.setUserType(UserTypes.SYSTEM);
		return user;
	}

	@Test
	void missingAccountWithoutPassword_doesNotCreateAndDoesNotFail() throws Exception {
		when(userMapper.findByUsername("iam-admin")).thenReturn(null);

		run();

		verify(advisoryLock).lockXact(PostgresAdvisoryLock.LOCK_PLATFORM_ADMIN_BOOTSTRAP);
		verify(userMapper, never()).insert(any());
		verify(credentialMapper, never()).insert(any());
		verify(userRoleMapper, never()).insert(any());
	}

	@Test
	void missingAccountWithWeakPassword_doesNotCreate() throws Exception {
		config.setPassword("short");
		when(userMapper.findByUsername("iam-admin")).thenReturn(null);

		run();

		verify(userMapper, never()).insert(any());
		verify(passwordEncoder, never()).encode(anyString());
	}

	@Test
	void missingAccountWithConflictingEmail_doesNotCreate() throws Exception {
		config.setPassword(FAKE_PASSWORD);
		config.setEmail("Taken@Example.invalid");
		User human = new User();
		human.setId(UUID.randomUUID());
		human.setEmail("taken@example.invalid");
		when(userMapper.findByUsername("iam-admin")).thenReturn(null);
		when(userMapper.findAllByEmailIgnoreCase("taken@example.invalid")).thenReturn(List.of(human));

		run();

		verify(userMapper, never()).insert(any());
	}

	@Test
	void missingAccountWithPassword_createsSystemAdminWithPlatformAdminRole() throws Exception {
		config.setPassword(FAKE_PASSWORD);
		when(userMapper.findByUsername("iam-admin")).thenReturn(null);
		when(passwordEncoder.encode(FAKE_PASSWORD)).thenReturn("bcrypt-hash");
		stubPlatform();

		run();

		ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
		verify(userMapper).insert(userCaptor.capture());
		User created = userCaptor.getValue();
		assertThat(created.getUsername()).isEqualTo("iam-admin");
		assertThat(created.getDisplayName()).isEqualTo("系统管理员");
		assertThat(created.getEmail()).isEqualTo(IamProperties.SystemAdmin.DEFAULT_EMAIL);
		assertThat(created.getStatus()).isEqualTo("ACTIVE");
		assertThat(created.getUserType()).isEqualTo(UserTypes.SYSTEM);

		ArgumentCaptor<Credential> credentialCaptor = ArgumentCaptor.forClass(Credential.class);
		verify(credentialMapper).insert(credentialCaptor.capture());
		assertThat(credentialCaptor.getValue().getType()).isEqualTo(AuthService.CREDENTIAL_PASSWORD);
		assertThat(credentialCaptor.getValue().getSecretHash()).isEqualTo("bcrypt-hash");
		assertThat(credentialCaptor.getValue().getUserId()).isEqualTo(created.getId());

		ArgumentCaptor<TenantMembership> membershipCaptor = ArgumentCaptor.forClass(TenantMembership.class);
		verify(tenantMembershipMapper).insert(membershipCaptor.capture());
		assertThat(membershipCaptor.getValue().getTenantId()).isEqualTo(platform.getId());
		assertThat(membershipCaptor.getValue().getIsPrimary()).isTrue();
		assertThat(membershipCaptor.getValue().getStatus()).isEqualTo("ACTIVE");

		ArgumentCaptor<UserRole> roleCaptor = ArgumentCaptor.forClass(UserRole.class);
		verify(userRoleMapper).insert(roleCaptor.capture());
		assertThat(roleCaptor.getValue().getRoleId()).isEqualTo(platformAdmin.getId());
		assertThat(roleCaptor.getValue().getTenantId()).isEqualTo(platform.getId());

		@SuppressWarnings("unchecked")
		ArgumentCaptor<Map<String, Object>> afterCaptor = ArgumentCaptor.forClass(Map.class);
		verify(adminAuditService).record(eq("users"), eq(created.getId()), eq(AdminAuditService.CREATE), isNull(),
				afterCaptor.capture());
		assertThat(afterCaptor.getValue()).containsEntry("userType", "SYSTEM").containsEntry("passwordSet", true);
		assertThat(afterCaptor.getValue().values()).doesNotContain(FAKE_PASSWORD, "bcrypt-hash");
	}

	@Test
	void emptyEmailOverride_createsAccountWithoutEmail() throws Exception {
		config.setPassword(FAKE_PASSWORD);
		config.setEmail("");
		when(userMapper.findByUsername("iam-admin")).thenReturn(null);
		when(passwordEncoder.encode(FAKE_PASSWORD)).thenReturn("bcrypt-hash");
		stubPlatform();

		run();

		ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
		verify(userMapper).insert(userCaptor.capture());
		assertThat(userCaptor.getValue().getEmail()).isNull();
	}

	@Test
	void customUsernameDisplayNameAndEmail_areUsed() throws Exception {
		config.setUsername("  ops-robot ");
		config.setDisplayName("运维机器人");
		config.setEmail(" Robot@Example.invalid ");
		config.setPassword(FAKE_PASSWORD);
		when(userMapper.findByUsername("ops-robot")).thenReturn(null);
		when(userMapper.findAllByEmailIgnoreCase("robot@example.invalid")).thenReturn(List.of());
		when(passwordEncoder.encode(FAKE_PASSWORD)).thenReturn("bcrypt-hash");
		stubPlatform();

		run();

		ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
		verify(userMapper).insert(userCaptor.capture());
		assertThat(userCaptor.getValue().getUsername()).isEqualTo("ops-robot");
		assertThat(userCaptor.getValue().getDisplayName()).isEqualTo("运维机器人");
		assertThat(userCaptor.getValue().getEmail()).isEqualTo("robot@example.invalid");
	}

	@Test
	void existingAccount_neverOverwritesPassword_andIsIdempotent() throws Exception {
		config.setPassword(FAKE_PASSWORD);
		User user = existingSystemAdmin();
		when(userMapper.findByUsername("iam-admin")).thenReturn(user);
		stubPlatform();
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(platform.getId());
		membership.setUserId(user.getId());
		membership.setIsPrimary(true);
		membership.setStatus("ACTIVE");
		when(tenantMembershipMapper.findByTenantIdAndUserId(platform.getId(), user.getId())).thenReturn(membership);
		when(userRoleMapper.findByTenantIdAndUserIdAndRoleId(platform.getId(), user.getId(), platformAdmin.getId()))
				.thenReturn(new UserRole());

		run();

		verify(passwordEncoder, never()).encode(anyString());
		verify(credentialMapper, never()).insert(any());
		verify(credentialMapper, never()).updateSecretHash(any());
		verify(userMapper, never()).insert(any());
		verify(userMapper, never()).updateUserType(any(), any());
		verify(userMapper, never()).updateStatus(any(), any());
		verify(tenantMembershipMapper, never()).insert(any());
		verify(tenantMembershipMapper, never()).activateAsPrimary(any(), any());
		verify(userRoleMapper, never()).insert(any());
		verify(adminAuditService, never()).record(anyString(), any(UUID.class), anyString(), any(), any());
	}

	@Test
	void existingHumanOrDisabledAccount_isRepairedToActiveSystemAdmin() throws Exception {
		User user = existingSystemAdmin();
		user.setUserType("HUMAN");
		user.setStatus("DISABLED");
		when(userMapper.findByUsername("iam-admin")).thenReturn(user);
		stubPlatform();
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(platform.getId());
		membership.setUserId(user.getId());
		membership.setIsPrimary(false);
		membership.setStatus("DISABLED");
		when(tenantMembershipMapper.findByTenantIdAndUserId(platform.getId(), user.getId())).thenReturn(membership);
		when(userRoleMapper.findByTenantIdAndUserIdAndRoleId(platform.getId(), user.getId(), platformAdmin.getId()))
				.thenReturn(null);

		run();

		verify(userMapper).updateUserType(user.getId(), UserTypes.SYSTEM);
		verify(userMapper).updateStatus(user.getId(), "ACTIVE");
		verify(tenantMembershipMapper).activateAsPrimary(platform.getId(), user.getId());
		verify(userRoleMapper).insert(any(UserRole.class));
		verify(passwordEncoder, never()).encode(anyString());
		verify(credentialMapper, never()).insert(any());
	}

	@Test
	void missingPlatformTenantAndRole_areCreated() throws Exception {
		config.setPassword(FAKE_PASSWORD);
		when(userMapper.findByUsername("iam-admin")).thenReturn(null);
		when(passwordEncoder.encode(FAKE_PASSWORD)).thenReturn("bcrypt-hash");
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(null);

		run();

		ArgumentCaptor<Tenant> tenantCaptor = ArgumentCaptor.forClass(Tenant.class);
		verify(tenantMapper).insert(tenantCaptor.capture());
		assertThat(tenantCaptor.getValue().getCode()).isEqualTo("platform");
		ArgumentCaptor<Role> roleCaptor = ArgumentCaptor.forClass(Role.class);
		verify(roleMapper).insert(roleCaptor.capture());
		assertThat(roleCaptor.getValue().getCode()).isEqualTo("platform.admin");
		assertThat(roleCaptor.getValue().getAppId()).isNull();
		assertThat(roleCaptor.getValue().getTenantId()).isEqualTo(tenantCaptor.getValue().getId());
	}

	@Test
	void systemAdminConfig_toStringMasksPassword() {
		config.setPassword(FAKE_PASSWORD);

		assertThat(config.toString()).doesNotContain(FAKE_PASSWORD).contains("******");
	}
}
