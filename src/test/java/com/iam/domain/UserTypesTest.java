package com.iam.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UserTypesTest {

	@Test
	void normalize_defaultsToHumanForMissingOrUnknownValues() {
		assertThat(UserTypes.normalize(null)).isEqualTo(UserTypes.HUMAN);
		assertThat(UserTypes.normalize("  ")).isEqualTo(UserTypes.HUMAN);
		assertThat(UserTypes.normalize("robot")).isEqualTo(UserTypes.HUMAN);
		assertThat(UserTypes.normalize(" system ")).isEqualTo(UserTypes.SYSTEM);
	}

	@Test
	void isSystem_onlyForExplicitSystem() {
		User user = new User();
		assertThat(UserTypes.isSystem(null)).isFalse();
		assertThat(UserTypes.isSystem(user)).isFalse();
		user.setUserType("HUMAN");
		assertThat(UserTypes.isSystem(user)).isFalse();
		user.setUserType("SYSTEM");
		assertThat(UserTypes.isSystem(user)).isTrue();
	}
}
