package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.PostgresAdvisoryLock;
import com.iam.domain.Role;
import com.iam.domain.User;
import com.iam.domain.UserTypes;
import com.iam.mapper.UserRoleMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.support.AuthContextTestSupport;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PrivilegedAccountGuardTest {

	private static final UUID OPERATOR_ID = UUID.fromString("99999999-9999-9999-9999-999999999999");
	private static final UUID PLATFORM_TENANT_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");

	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private UserRoleMapper userRoleMapper;
	@Mock
	private PostgresAdvisoryLock advisoryLock;

	@InjectMocks
	private PrivilegedAccountGuard guard;

	private User target;

	@BeforeEach
	void setUp() {
		AuthContextTestSupport.bindUser(OPERATOR_ID, List.of(), null);
		target = TestFixtures.activeUser();
	}

	@AfterEach
	void tearDown() {
		AuthContextTestSupport.clear();
	}

	private static Role platformAdminRole() {
		Role role = new Role();
		role.setId(UUID.randomUUID());
		role.setTenantId(PLATFORM_TENANT_ID);
		role.setCode(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN);
		return role;
	}

	private static int codeOf(Throwable ex) {
		return ((BusinessException) ex).getCode();
	}

	private void stubOtherActiveAdmins(long count) {
		when(userRoleMapper.countActivePlatformAdminsExcluding(PlatformAdminAuthorization.PLATFORM_TENANT_CODE,
				PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN, target.getId())).thenReturn(count);
	}

	// ---- 停用 / 启用 ----

	@Test
	void statusChange_plainUserByTenantAdmin_isAllowed() {
		when(authorization.isUserPlatformAdmin(target.getId())).thenReturn(false);

		assertThatCode(() -> guard.checkStatusChange(target, "DISABLED")).doesNotThrowAnyException();
		verify(authorization, never()).isPlatformAdmin();
	}

	@Test
	void statusChange_disablingSystemAccount_isRefused() {
		target.setUserType(UserTypes.SYSTEM);

		assertThatThrownBy(() -> guard.checkStatusChange(target, "DISABLED"))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex))
						.isEqualTo(ErrorCodes.SYSTEM_ACCOUNT_PROTECTED))
				.hasMessageContaining("系统账号，不能停用");
	}

	@Test
	void statusChange_disablingSelf_isRefused() {
		AuthContextTestSupport.bindUser(target.getId(), List.of(), null);

		assertThatThrownBy(() -> guard.checkStatusChange(target, "DISABLED"))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex))
						.isEqualTo(ErrorCodes.SELF_PROTECTION))
				.hasMessage("不能停用自己的账号");
	}

	@Test
	void statusChange_platformAdminTargetByTenantAdmin_isForbidden() {
		when(authorization.isUserPlatformAdmin(target.getId())).thenReturn(true);
		when(authorization.isPlatformAdmin()).thenReturn(false);

		assertThatThrownBy(() -> guard.checkStatusChange(target, "DISABLED"))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex)).isEqualTo(ErrorCodes.FORBIDDEN))
				.hasMessageContaining("只有平台超级管理员才能停用或启用");
		verify(userRoleMapper, never()).countActivePlatformAdminsExcluding(any(), any(), any());
	}

	@Test
	void statusChange_enablingPlatformAdminByTenantAdmin_isForbiddenToo() {
		target.setStatus("DISABLED");
		when(authorization.isUserPlatformAdmin(target.getId())).thenReturn(true);
		when(authorization.isPlatformAdmin()).thenReturn(false);

		assertThatThrownBy(() -> guard.checkStatusChange(target, "ACTIVE"))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex)).isEqualTo(ErrorCodes.FORBIDDEN));
	}

	@Test
	void statusChange_disablingLastActivePlatformAdmin_isRefused() {
		when(authorization.isUserPlatformAdmin(target.getId())).thenReturn(true);
		when(authorization.isPlatformAdmin()).thenReturn(true);
		stubOtherActiveAdmins(0);

		assertThatThrownBy(() -> guard.checkStatusChange(target, "DISABLED"))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex))
						.isEqualTo(ErrorCodes.LAST_PLATFORM_ADMIN))
				.hasMessageContaining("最后一个有效的平台超级管理员");
		verify(advisoryLock).lockXact(PostgresAdvisoryLock.LOCK_PLATFORM_ADMIN_GUARD);
	}

	@Test
	void statusChange_disablingPlatformAdminWhenOthersRemain_isAllowed() {
		when(authorization.isUserPlatformAdmin(target.getId())).thenReturn(true);
		when(authorization.isPlatformAdmin()).thenReturn(true);
		stubOtherActiveAdmins(2);

		assertThatCode(() -> guard.checkStatusChange(target, "DISABLED")).doesNotThrowAnyException();
	}

	@Test
	void statusChange_enablingAlreadyDisabledPlatformAdmin_skipsLastAdminCount() {
		target.setStatus("DISABLED");
		when(authorization.isUserPlatformAdmin(target.getId())).thenReturn(true);
		when(authorization.isPlatformAdmin()).thenReturn(true);

		assertThatCode(() -> guard.checkStatusChange(target, "ACTIVE")).doesNotThrowAnyException();
		verify(advisoryLock, never()).lockXact(anyLong());
	}

	// ---- 改资料 / 重置密码 ----

	@Test
	void profileUpdate_systemAccountUsernameChange_isRefused() {
		target.setUserType(UserTypes.SYSTEM);

		assertThatThrownBy(() -> guard.checkProfileUpdate(target, true))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex))
						.isEqualTo(ErrorCodes.SYSTEM_ACCOUNT_PROTECTED));
	}

	@Test
	void profileUpdate_systemAccountDisplayNameByPlatformAdmin_isAllowed() {
		target.setUserType(UserTypes.SYSTEM);
		when(authorization.isUserPlatformAdmin(target.getId())).thenReturn(true);
		when(authorization.isPlatformAdmin()).thenReturn(true);

		assertThatCode(() -> guard.checkProfileUpdate(target, false)).doesNotThrowAnyException();
	}

	@Test
	void profileUpdate_platformAdminTargetByTenantAdmin_isForbidden() {
		when(authorization.isUserPlatformAdmin(target.getId())).thenReturn(true);
		when(authorization.isPlatformAdmin()).thenReturn(false);

		assertThatThrownBy(() -> guard.checkProfileUpdate(target, false))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex)).isEqualTo(ErrorCodes.FORBIDDEN));
	}

	@Test
	void passwordReset_platformAdminTargetByNonPlatformAdmin_isForbidden() {
		when(authorization.isUserPlatformAdmin(target.getId())).thenReturn(true);
		when(authorization.isPlatformAdmin()).thenReturn(false);

		assertThatThrownBy(() -> guard.checkPasswordReset(target))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex)).isEqualTo(ErrorCodes.FORBIDDEN));
	}

	// ---- 移除角色 ----

	@Test
	void removePlatformAdmin_byTenantAdmin_isForbidden() {
		when(authorization.isPlatformAdmin()).thenReturn(false);

		assertThatThrownBy(() -> guard.checkRoleRemoval(target, PLATFORM_TENANT_ID, platformAdminRole()))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex)).isEqualTo(ErrorCodes.FORBIDDEN))
				.hasMessage("只有平台超级管理员才能移除 platform.admin");
	}

	@Test
	void removePlatformAdmin_fromSystemAccount_isRefused() {
		target.setUserType(UserTypes.SYSTEM);
		when(authorization.isPlatformAdmin()).thenReturn(true);

		assertThatThrownBy(() -> guard.checkRoleRemoval(target, PLATFORM_TENANT_ID, platformAdminRole()))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex))
						.isEqualTo(ErrorCodes.SYSTEM_ACCOUNT_PROTECTED));
	}

	@Test
	void removePlatformAdmin_fromSelf_isRefused() {
		AuthContextTestSupport.bindUser(target.getId(), List.of(), null);
		when(authorization.isPlatformAdmin()).thenReturn(true);

		assertThatThrownBy(() -> guard.checkRoleRemoval(target, PLATFORM_TENANT_ID, platformAdminRole()))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex))
						.isEqualTo(ErrorCodes.SELF_PROTECTION));
	}

	@Test
	void removePlatformAdmin_fromLastActiveAdmin_isRefused() {
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(authorization.isUserPlatformAdmin(target.getId())).thenReturn(true);
		stubOtherActiveAdmins(0);

		assertThatThrownBy(() -> guard.checkRoleRemoval(target, PLATFORM_TENANT_ID, platformAdminRole()))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex))
						.isEqualTo(ErrorCodes.LAST_PLATFORM_ADMIN));
	}

	@Test
	void removePlatformAdmin_whenAnotherActiveAdminRemains_isAllowed() {
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(authorization.isUserPlatformAdmin(target.getId())).thenReturn(true);
		stubOtherActiveAdmins(1);

		assertThatCode(() -> guard.checkRoleRemoval(target, PLATFORM_TENANT_ID, platformAdminRole()))
				.doesNotThrowAnyException();
		verify(advisoryLock).lockXact(eq(PostgresAdvisoryLock.LOCK_PLATFORM_ADMIN_GUARD));
	}

	@Test
	void removeOwnTenantAdmin_isRefused() {
		AuthContextTestSupport.bindUser(target.getId(), List.of(), null);

		assertThatThrownBy(() -> guard.checkRoleRemoval(target, TestFixtures.TENANT_ID, TestFixtures.tenantAdminRole()))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex))
						.isEqualTo(ErrorCodes.SELF_PROTECTION))
				.hasMessageContaining("tenant.admin");
	}

	@Test
	void removeOtherUsersTenantAdmin_isAllowed() {
		assertThatCode(() -> guard.checkRoleRemoval(target, TestFixtures.TENANT_ID, TestFixtures.tenantAdminRole()))
				.doesNotThrowAnyException();
	}

	@Test
	void removeAppScopedRoleFromSelf_isNotTouchedByGuard() {
		AuthContextTestSupport.bindUser(target.getId(), List.of(), null);
		Role appRole = new Role();
		appRole.setId(UUID.randomUUID());
		appRole.setAppId(UUID.randomUUID());
		appRole.setCode("admin");

		assertThatCode(() -> guard.checkRoleRemoval(target, TestFixtures.TENANT_ID, appRole))
				.doesNotThrowAnyException();
	}

	// ---- 外部身份绑定 ----

	@Test
	void externalIdentityBinding_systemAccount_isRefused() {
		target.setUserType(UserTypes.SYSTEM);

		assertThatThrownBy(() -> guard.checkExternalIdentityBinding(target, "钉钉"))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex))
						.isEqualTo(ErrorCodes.SYSTEM_ACCOUNT_PROTECTED))
				.hasMessageContaining("不能绑定钉钉身份");
	}

	@Test
	void externalIdentityBinding_humanAccount_isAllowed() {
		assertThatCode(() -> guard.checkExternalIdentityBinding(target, "钉钉")).doesNotThrowAnyException();
	}

	// ---- 测试用物理删除 ----

	@Test
	void hardDelete_plainUserByPlatformAdmin_isAllowed() {
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(authorization.isUserPlatformAdmin(target.getId())).thenReturn(false);

		assertThatCode(() -> guard.checkHardDelete(target)).doesNotThrowAnyException();
	}

	@Test
	void hardDelete_byNonPlatformAdmin_isRefused() {
		when(authorization.isPlatformAdmin()).thenReturn(false);

		assertThatThrownBy(() -> guard.checkHardDelete(target))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex)).isEqualTo(ErrorCodes.FORBIDDEN));
	}

	@Test
	void hardDelete_systemAccount_isRefused() {
		when(authorization.isPlatformAdmin()).thenReturn(true);
		target.setUserType(UserTypes.SYSTEM);

		assertThatThrownBy(() -> guard.checkHardDelete(target))
				.hasMessageContaining("系统账号")
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex))
						.isEqualTo(ErrorCodes.SYSTEM_ACCOUNT_PROTECTED));
	}

	@Test
	void hardDelete_self_isRefused() {
		when(authorization.isPlatformAdmin()).thenReturn(true);
		target.setId(OPERATOR_ID);

		assertThatThrownBy(() -> guard.checkHardDelete(target))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex))
						.isEqualTo(ErrorCodes.SELF_PROTECTION));
	}

	@Test
	void hardDelete_lastPlatformAdmin_isRefused() {
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(authorization.isUserPlatformAdmin(target.getId())).thenReturn(true);
		stubOtherActiveAdmins(0);

		assertThatThrownBy(() -> guard.checkHardDelete(target))
				.satisfies(ex -> org.assertj.core.api.Assertions.assertThat(codeOf(ex))
						.isEqualTo(ErrorCodes.LAST_PLATFORM_ADMIN));
		verify(advisoryLock).lockXact(anyLong());
	}

	@Test
	void hardDelete_platformAdminWithAnotherActiveAdmin_isAllowed() {
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(authorization.isUserPlatformAdmin(target.getId())).thenReturn(true);
		stubOtherActiveAdmins(1);

		assertThatCode(() -> guard.checkHardDelete(target)).doesNotThrowAnyException();
	}
}
