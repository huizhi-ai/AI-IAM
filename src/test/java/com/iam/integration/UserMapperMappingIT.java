package com.iam.integration;

import com.iam.domain.User;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UserMapperMappingIT extends AbstractIntegrationTest {

	@Test
	void findByEmail_mapsPrimaryKey() {
		String email = uniqueEmail();
		UUID expectedId = UUID.randomUUID();
		runCommitted(() -> {
			User user = new User();
			user.setId(expectedId);
			user.setEmail(email);
			user.setDisplayName("Mapping Test");
			user.setStatus("ACTIVE");
			userMapper.insert(user);
		});

		UUID fromJdbc = jdbcTemplate.queryForObject(
				"SELECT id FROM users WHERE email = ?",
				UUID.class,
				email);
		User fromMapper = userMapper.findByEmail(email);

		assertThat(fromJdbc).isEqualTo(expectedId);
		assertThat(fromMapper).isNotNull();
		assertThat(fromMapper.getId()).isEqualTo(expectedId);
	}
}
