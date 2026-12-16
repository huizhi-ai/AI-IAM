package com.iam.bootstrap;

import com.iam.common.AmbiguousEmailException;
import com.iam.config.IamProperties;
import com.iam.config.PostgresAdvisoryLock;
import com.iam.domain.Credential;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserRole;
import com.iam.mapper.CredentialMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserRoleMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.service.AuthService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlatformAdminBootstrapTest {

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

	@InjectMocks
	private PlatformAdminBootstrap bootstrap;

	@Captor
	private ArgumentCaptor<Tenant> tenantCaptor;

	@Captor
	private ArgumentCaptor<Role> roleCaptor;

	@Captor
	private ArgumentCaptor<User> userCaptor;

	@Captor
	private ArgumentCaptor<TenantMembership> membershipCaptor;

	@Captor
	private ArgumentCaptor<UserRole> userRoleCaptor;

	@Test
	void run_skipsWhenNoEmailsConfigured() throws Exception {
		when(iamProperties.resolvePlatformAdminEmails()).thenReturn(List.of());

		bootstrap.run(new DefaultApplicationArguments(new String[0]));

		verify(tenantMapper, never()).findByCode(any());
	}

	@Test
	void run_bootstrapsPlatformTenantAndAdminUser() throws Exception {
		stubFreshBootstrap("admin@example.com");

		bootstrap.run(new DefaultApplicationArguments(new String[0]));

		verify(tenantMapper).insert(tenantCaptor.capture());
		Tenant tenant = tenantCaptor.getValue();
		assertThat(tenant.getCode()).isEqualTo(PlatformAdminAuthorization.PLATFORM_TENANT_CODE);
		assertThat(tenant.getName()).isEqualTo("Platform");
		assertThat(tenant.getStatus()).isEqualTo("ACTIVE");

		verify(roleMapper).insert(roleCaptor.capture());
		Role role = roleCaptor.getValue();
		assertThat(role.getTenantId()).isEqualTo(tenant.getId());
		assertThat(role.getCode()).isEqualTo(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN);
		assertThat(role.getName()).isEqualTo("Platform Admin");
		assertThat(role.getDataScope()).isEqualTo("TENANT");

		verify(userMapper).insert(userCaptor.capture());
		User user = userCaptor.getValue();
		assertThat(user.getEmail()).isEqualTo("admin@example.com");
		assertThat(user.getUsername()).isEqualTo("admin");
		assertThat(user.getDisplayName()).isEqualTo("admin");
		assertThat(user.getStatus()).isEqualTo("ACTIVE");

		verify(tenantMembershipMapper).insert(membershipCaptor.capture());
		TenantMembership membership = membershipCaptor.getValue();
		assertThat(membership.getTenantId()).isEqualTo(tenant.getId());
		assertThat(membership.getUserId()).isEqualTo(user.getId());
		assertThat(membership.getIsPrimary()).isTrue();
		assertThat(membership.getStatus()).isEqualTo("ACTIVE");

		verify(userRoleMapper).insert(userRoleCaptor.capture());
		UserRole userRole = userRoleCaptor.getValue();
		assertThat(userRole.getTenantId()).isEqualTo(tenant.getId());
		assertThat(userRole.getUserId()).isEqualTo(user.getId());
		assertThat(userRole.getRoleId()).isEqualTo(role.getId());
		verify(credentialMapper, never()).insert(any());
	}

	@Test
	void run_setsDevAdminPassword_whenConfiguredAndUserHasNoPassword() throws Exception {
		stubFreshBootstrap("admin@example.com");
		when(iamProperties.getDevAdminPassword()).thenReturn("PocAdmin123");
		when(passwordEncoder.encode("PocAdmin123")).thenReturn("hash");
		when(credentialMapper.findByUserIdAndType(any(), eq(AuthService.CREDENTIAL_PASSWORD))).thenReturn(null);

		bootstrap.run(new DefaultApplicationArguments(new String[0]));

		verify(userMapper).insert(userCaptor.capture());
		ArgumentCaptor<Credential> credentialCaptor = ArgumentCaptor.forClass(Credential.class);
		verify(credentialMapper).insert(credentialCaptor.capture());
		assertThat(credentialCaptor.getValue().getUserId()).isEqualTo(userCaptor.getValue().getId());
		assertThat(credentialCaptor.getValue().getType()).isEqualTo(AuthService.CREDENTIAL_PASSWORD);
		assertThat(credentialCaptor.getValue().getSecretHash()).isEqualTo("hash");
	}

	@Test
	void run_bootstrapsMultipleEmails_onlyFirstGetsAdminUsername() throws Exception {
		stubFreshBootstrap("admin@example.com", "ops@example.com");

		bootstrap.run(new DefaultApplicationArguments(new String[0]));

		verify(userMapper, times(2)).insert(userCaptor.capture());
		List<User> users = userCaptor.getAllValues();
		assertThat(users).hasSize(2);
		assertThat(users.get(0).getEmail()).isEqualTo("admin@example.com");
		assertThat(users.get(0).getUsername()).isEqualTo("admin");
		assertThat(users.get(1).getEmail()).isEqualTo("ops@example.com");
		assertThat(users.get(1).getUsername()).isNull();

		verify(tenantMembershipMapper, times(2)).insert(any());
		verify(userRoleMapper, times(2)).insert(any());
	}

	@Test
	void run_reusesExistingTenantAndUserWithoutInsert() throws Exception {
		when(iamProperties.resolvePlatformAdminEmails()).thenReturn(List.of("admin@example.com"));
		Tenant existingTenant = new Tenant();
		existingTenant.setId(UUID.randomUUID());
		existingTenant.setCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE);
		User existingUser = new User();
		existingUser.setId(UUID.randomUUID());
		existingUser.setEmail("admin@example.com");
		Role existingRole = new Role();
		existingRole.setId(UUID.randomUUID());
		existingRole.setTenantId(existingTenant.getId());
		existingRole.setCode(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN);
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(existingTenant);
		when(roleMapper.findByTenantIdAndCode(existingTenant.getId(), PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN))
				.thenReturn(existingRole);
		when(userMapper.findByEmail("admin@example.com")).thenReturn(existingUser);
		when(tenantMembershipMapper.findByTenantIdAndUserId(existingTenant.getId(), existingUser.getId()))
				.thenReturn(new TenantMembership());
		when(userRoleMapper.findByTenantIdAndUserIdAndRoleId(existingTenant.getId(), existingUser.getId(), existingRole.getId()))
				.thenReturn(new UserRole());

		bootstrap.run(new DefaultApplicationArguments(new String[0]));

		verify(tenantMapper, never()).insert(any());
		verify(roleMapper, never()).insert(any());
		verify(userMapper, never()).insert(any());
		verify(tenantMembershipMapper, never()).insert(any());
		verify(userRoleMapper, never()).insert(any());
	}

	@Test
	void run_ambiguousAdminEmail_isSkipped_otherAdminsStillBootstrapped() throws Exception {
		stubFreshBootstrap("good@example.com");
		when(iamProperties.resolvePlatformAdminEmails()).thenReturn(List.of("dup@example.com", "good@example.com"));
		User a = new User();
		a.setId(UUID.randomUUID());
		a.setEmail("dup@example.com");
		User b = new User();
		b.setId(UUID.randomUUID());
		b.setEmail("DUP@example.com");
		when(userMapper.findByEmail("dup@example.com"))
				.thenThrow(new AmbiguousEmailException("dup@example.com", List.of(a, b)));

		bootstrap.run(new DefaultApplicationArguments(new String[0]));

		verify(userMapper, times(1)).insert(userCaptor.capture());
		assertThat(userCaptor.getValue().getEmail()).isEqualTo("good@example.com");
		verify(userRoleMapper, times(1)).insert(any());
		verify(tenantMembershipMapper, never()).findByTenantIdAndUserId(any(), eq(a.getId()));
		verify(tenantMembershipMapper, never()).findByTenantIdAndUserId(any(), eq(b.getId()));
	}

	private void stubFreshBootstrap(String... emails) {
		when(iamProperties.resolvePlatformAdminEmails()).thenReturn(List.of(emails));
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(null);
		for (String email : emails) {
			when(userMapper.findByEmail(email)).thenReturn(null);
		}
		when(userMapper.findByUsername("admin")).thenReturn(null);
		when(roleMapper.findByTenantIdAndCode(any(), eq(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN))).thenReturn(null);
		when(tenantMembershipMapper.findByTenantIdAndUserId(any(), any())).thenReturn(null);
		when(userRoleMapper.findByTenantIdAndUserIdAndRoleId(any(), any(), any())).thenReturn(null);
	}
}
