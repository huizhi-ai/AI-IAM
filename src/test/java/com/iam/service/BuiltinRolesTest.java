package com.iam.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BuiltinRolesTest {

	@Test
	void reservedTenantRoles_areBuiltin() {
		assertThat(BuiltinRoles.isBuiltin(null, "platform.admin")).isTrue();
		assertThat(BuiltinRoles.isBuiltin(null, "TENANT.ADMIN")).isTrue();
		assertThat(BuiltinRoles.isBuiltin(null, "viewer")).isFalse();
	}

	@Test
	void appRoles_areNotReservedByCode() {
		assertThat(BuiltinRoles.isBuiltin("demo", "admin")).isFalse();
		assertThat(BuiltinRoles.isBuiltin("demo", "member")).isFalse();
		assertThat(BuiltinRoles.isBuiltin("demo", "platform.admin")).isFalse();
		assertThat(BuiltinRoles.isBuiltin("demo", null)).isFalse();
	}
}
