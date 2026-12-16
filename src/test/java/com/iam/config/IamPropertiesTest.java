package com.iam.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IamPropertiesTest {

	@Test
	void resolvePlatformAdminEmails_normalizesAndDeduplicates() {
		IamProperties properties = new IamProperties();
		properties.setPlatformAdminEmails(List.of(" A@Example.com ", "b@example.com", "A@Example.com"));

		assertThat(properties.resolvePlatformAdminEmails())
				.containsExactly("a@example.com", "b@example.com");
	}

	@Test
	void resolvePlatformAdminEmails_splitsOnCommaSemicolonAndWhitespace() {
		IamProperties properties = new IamProperties();
		properties.setPlatformAdminEmails(List.of("a@x.com,b@y.com; c@z.com"));

		assertThat(properties.resolvePlatformAdminEmails())
				.containsExactly("a@x.com", "b@y.com", "c@z.com");
	}

	@Test
	void resolvePlatformAdminEmails_returnsEmptyWhenBlank() {
		IamProperties properties = new IamProperties();
		properties.setPlatformAdminEmails(List.of("  ", ""));

		assertThat(properties.resolvePlatformAdminEmails()).isEmpty();
	}
}
