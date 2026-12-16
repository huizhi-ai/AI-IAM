package com.iam.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DataScopesTest {

	@Test
	void isAtLeastAsWide_ordersFromNarrowToWide() {
		assertThat(DataScopes.isAtLeastAsWide(DataScopes.DEPT_AND_CHILDREN, DataScopes.DEPT_AND_CHILDREN)).isTrue();
		assertThat(DataScopes.isAtLeastAsWide(DataScopes.TENANT, DataScopes.DEPT_AND_CHILDREN)).isTrue();
		assertThat(DataScopes.isAtLeastAsWide(DataScopes.DEPT_AND_CHILDREN, DataScopes.TENANT)).isFalse();
		assertThat(DataScopes.isAtLeastAsWide(DataScopes.SELF, DataScopes.DEPT_AND_CHILDREN)).isFalse();
		assertThat(DataScopes.isAtLeastAsWide(null, DataScopes.SELF)).isFalse();
		assertThat(DataScopes.isAtLeastAsWide("BOGUS", DataScopes.SELF)).isFalse();
	}
}
