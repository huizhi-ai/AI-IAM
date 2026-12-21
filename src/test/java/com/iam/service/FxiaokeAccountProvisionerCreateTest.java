package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.config.FxiaokeProperties;
import com.iam.domain.App;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.User;
import com.iam.mapper.AppMapper;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserRoleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FxiaokeAccountProvisionerCreateTest {

	@Mock
	private FxiaokeProperties fxiaokeProperties;
	@Mock
	private FederatedIdentityMapper federatedIdentityMapper;
	@Mock
	private UserMapper userMapper;
	@Mock
	private TenantMapper tenantMapper;
	@Mock
	private TenantMembershipMapper tenantMembershipMapper;
	@Mock
	private RoleMapper roleMapper;
	@Mock
	private UserRoleMapper userRoleMapper;
	@Mock
	private AppMapper appMapper;
	@Mock
	private UserAppAssignmentMapper userAppAssignmentMapper;

	private FxiaokeAccountProvisioner provisioner;

	@BeforeEach
	void setUp() {
		provisioner = new FxiaokeAccountProvisioner(
				fxiaokeProperties, federatedIdentityMapper, userMapper, tenantMapper,
				tenantMembershipMapper, roleMapper, userRoleMapper, appMapper, userAppAssignmentMapper,
				new AppDefaultRoles(new com.iam.config.IamProperties()),
				new com.iam.security.PrincipalLiveCache());
	}

	@Test
	void createForOpenUserId_createsUserMembershipRolesAppsAndIdentity() {
		Tenant tenant = new Tenant();
		tenant.setId(UUID.randomUUID());
		tenant.setCode("demo");
		tenant.setStatus("ACTIVE");
		when(fxiaokeProperties.getDefaultTenantCode()).thenReturn("demo");
		when(tenantMapper.findByCode("demo")).thenReturn(tenant);
		when(fxiaokeProperties.resolveDefaultRoleCodes()).thenReturn(List.of("user"));
		when(fxiaokeProperties.resolveDefaultAppCodes()).thenReturn(List.of("notes"));

		Role role = new Role();
		role.setId(UUID.randomUUID());
		when(roleMapper.findByTenantIdAndCode(tenant.getId(), "user")).thenReturn(role);

		App app = new App();
		app.setId(UUID.randomUUID());
		app.setEnabled(true);
		when(appMapper.findByTenantIdAndCode(tenant.getId(), "notes")).thenReturn(app);

		FederatedIdentity identity = provisioner.createForOpenUserId("FSUID_1001", null, null, "13800000000");

		assertThat(identity.getSubject()).isEqualTo("FSUID_1001");
		assertThat(identity.getEmail()).isEqualTo("FSUID_1001@fxiaoke.local");

		ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
		verify(userMapper).insert(userCaptor.capture());
		assertThat(userCaptor.getValue().getDisplayName()).isEqualTo("纷享用户-FSUID_1001");
		verify(tenantMembershipMapper).insert(any());
		verify(userRoleMapper).insert(any());
		verify(userAppAssignmentMapper).insert(any());
		verify(federatedIdentityMapper).insert(any());
	}

	@Test
	void createForOpenUserId_throwsWhenDefaultTenantMissing() {
		when(fxiaokeProperties.getDefaultTenantCode()).thenReturn("");

		assertThatThrownBy(() -> provisioner.createForOpenUserId("FSUID_1", "张三", "a@b.com", null))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("未配置默认租户");
	}
}
