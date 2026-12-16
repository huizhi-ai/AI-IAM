package com.iam.integration;

import com.iam.domain.User;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * users.phone 回填 SQL（UserMapper.fillPhoneIfBlank）在真实 Postgres 上：只填空值、绝不覆盖、原样保存。
 */
class FxiaokePhoneBackfillIT extends AbstractIntegrationTest {

	private static final String FX_PHONE = "+86-13800000000";

	@Test
	void fillsNullPhone_withRawValue() {
		User user = runCommitted(() -> seedActiveUser(uniqueEmail()));

		int updated = runCommitted(() -> userMapper.fillPhoneIfBlank(user.getId(), FX_PHONE));

		assertThat(updated).isEqualTo(1);
		assertThat(userMapper.findById(user.getId()).getPhone()).isEqualTo(FX_PHONE);
	}

	@Test
	void fillsBlankPhone() {
		User user = runCommitted(() -> seedActiveUser(uniqueEmail()));
		runCommitted(() -> jdbcTemplate.update("UPDATE users SET phone = '  ' WHERE id = ?", user.getId()));

		int updated = runCommitted(() -> userMapper.fillPhoneIfBlank(user.getId(), FX_PHONE));

		assertThat(updated).isEqualTo(1);
		assertThat(userMapper.findById(user.getId()).getPhone()).isEqualTo(FX_PHONE);
	}

	@Test
	void neverOverwritesExistingPhone() {
		User user = runCommitted(() -> {
			User u = new User();
			u.setId(java.util.UUID.randomUUID());
			u.setEmail(uniqueEmail());
			u.setDisplayName("Integration Test User");
			u.setPhone("13900000000");
			u.setStatus("ACTIVE");
			userMapper.insert(u);
			return u;
		});

		int updated = runCommitted(() -> userMapper.fillPhoneIfBlank(user.getId(), FX_PHONE));

		assertThat(updated).isZero();
		assertThat(userMapper.findById(user.getId()).getPhone()).isEqualTo("13900000000");
	}

	@Test
	void phoneOfExactly32Chars_fitsColumn() {
		User user = runCommitted(() -> seedActiveUser(uniqueEmail()));
		String max = "+86-" + "1".repeat(28);

		int updated = runCommitted(() -> userMapper.fillPhoneIfBlank(user.getId(), max));

		assertThat(updated).isEqualTo(1);
		assertThat(userMapper.findById(user.getId()).getPhone()).isEqualTo(max);
	}
}
