package com.iam.service;

import com.iam.config.IamProperties;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AppDefaultRolesTest {

	@Test
	void unconfigured_keepsLegacyBehaviour() {
		AppDefaultRoles defaults = new AppDefaultRoles(new IamProperties());

		assertThat(defaults.isConfigured("notes")).isFalse();
		assertThat(defaults.configured("notes")).isEmpty();
		assertThat(defaults.forNewAssignment("notes")).isEmpty();
	}

	@Test
	void blankValue_isUnconfigured() {
		IamProperties props = new IamProperties();
		props.setAppDefaultRoles(new java.util.LinkedHashMap<>(Map.of("notes", "  ")));

		assertThat(new AppDefaultRoles(props).isConfigured("notes")).isFalse();
	}

	@Test
	void configured_parsesDedupesKeepsOrder_andAlwaysIncludesEntryRole() {
		IamProperties props = new IamProperties();
		props.setAppDefaultRoles(new java.util.LinkedHashMap<>(Map.of("Notes", " field_rep, reviewer;field_rep user ")));
		AppDefaultRoles defaults = new AppDefaultRoles(props);

		assertThat(defaults.isConfigured("notes")).isTrue();
		assertThat(defaults.configured("notes")).containsExactly("field_rep", "reviewer");
		assertThat(defaults.forNewAssignment("notes")).containsExactly("user", "field_rep", "reviewer");
		assertThat(defaults.forNewAssignment("desk")).isEmpty();
	}
}
