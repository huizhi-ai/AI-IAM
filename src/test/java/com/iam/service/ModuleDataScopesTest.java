package com.iam.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ModuleDataScopesTest {

	@Test
	void unregisteredApps_haveNoModules() {
		assertThat(AppPermissionModules.moduleKeys("demo")).isEmpty();
		assertThat(AppPermissionModules.modulesOf("demo", "demo.tasks.read")).isEmpty();
		assertThat(AppPermissionModules.isModule("demo", "tasks")).isFalse();
		assertThat(AppPermissionModules.modulesOf(null, "demo.tasks.read")).isEmpty();
		assertThat(AppPermissionModules.modulesOf("demo", " ")).isEmpty();
	}
}
