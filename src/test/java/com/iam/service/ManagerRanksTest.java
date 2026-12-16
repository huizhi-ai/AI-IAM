package com.iam.service;

import com.iam.domain.Role;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ManagerRanksTest {

	private static final UUID APP_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

	@Test
	void tier_isOneOnlyWhenHoldingThisAppsAdminRole() {
		Role admin = role(APP_ID, "admin");
		Role director = role(APP_ID, "notes_director");
		Role otherAppAdmin = role(UUID.fromString("99999999-9999-9999-9999-999999999999"), "admin");
		Role tenantAdmin = role(null, "tenant.admin");

		assertThat(ManagerRanks.tier(List.of(admin, director), APP_ID)).isEqualTo(1);
		assertThat(ManagerRanks.tier(List.of(director), APP_ID)).isEqualTo(0);
		assertThat(ManagerRanks.tier(List.of(otherAppAdmin, tenantAdmin), APP_ID)).isEqualTo(0);
		assertThat(ManagerRanks.tier(List.of(), APP_ID)).isEqualTo(0);
		assertThat(ManagerRanks.tier(null, APP_ID)).isEqualTo(0);
	}

	@Test
	void isSameOrHigher_adminOutranksSameScopeDirector() {
		assertThat(ManagerRanks.isSameOrHigher(1, DataScopes.TENANT, 1, DataScopes.TENANT)).isTrue();
		assertThat(ManagerRanks.isSameOrHigher(0, DataScopes.TENANT, 0, DataScopes.TENANT)).isTrue();
		assertThat(ManagerRanks.isSameOrHigher(0, DataScopes.TENANT, 1, DataScopes.TENANT)).isFalse();
		assertThat(ManagerRanks.isSameOrHigher(1, DataScopes.TENANT, 0, DataScopes.TENANT)).isTrue();
		assertThat(ManagerRanks.isSameOrHigher(0, DataScopes.DEPT_AND_CHILDREN, 0, DataScopes.TENANT)).isFalse();
		assertThat(ManagerRanks.isSameOrHigher(0, DataScopes.TENANT, 0, DataScopes.DEPT_AND_CHILDREN)).isTrue();
	}

	private static Role role(UUID appId, String code) {
		Role role = new Role();
		role.setAppId(appId);
		role.setCode(code);
		role.setDataScope(DataScopes.TENANT);
		return role;
	}
}
