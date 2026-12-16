package com.iam.integration;

import com.iam.common.AmbiguousEmailException;
import com.iam.domain.User;
import com.iam.dto.LoginRequest;
import com.iam.dto.UserCreateRequest;
import com.iam.dto.UserUpdateRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * users.email 规范化（trim + 小写）与按邮箱忽略大小写查找，真实 Postgres。
 * 历史大小写数据用 mapper 直接插入模拟（不经过规范化）；邮箱都以小写 "it-" 开头、"@example.com" 结尾，便于基类清理。
 */
class UserEmailCaseInsensitivityIT extends AbstractIntegrationTest {

	private static final String PASSWORD = "password123";

	private String mixedCaseEmail(String tag) {
		return "it-" + tag + "-" + UUID.randomUUID().toString().toUpperCase() + "@example.com";
	}

	private static String shout(String email) {
		return email.toUpperCase();
	}

	@Test
	void adminCreate_storesLowercase_andRejectsCaseInsensitiveDuplicate() throws Exception {
		String mixed = mixedCaseEmail("Create");
		UserCreateRequest request = new UserCreateRequest();
		request.setEmail(mixed);
		request.setDisplayName("Case IT");

		MvcResult result = mockMvc.perform(post("/api/v1/users")
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.email").value(mixed.toLowerCase()))
				.andReturn();
		String id = objectMapper.readTree(result.getResponse().getContentAsString()).path("data").path("id").asText();
		assertThat(jdbcTemplate.queryForObject("SELECT email FROM users WHERE id = ?::uuid", String.class, id))
				.isEqualTo(mixed.toLowerCase());
		assertThat(jdbcTemplate.queryForObject("SELECT username FROM users WHERE id = ?::uuid", String.class, id))
				.isEqualTo(mixed.toLowerCase());

		UserCreateRequest duplicate = new UserCreateRequest();
		duplicate.setEmail(shout(mixed).replace("@EXAMPLE.COM", "@Example.Com"));
		duplicate.setDisplayName("Case IT dup");
		mockMvc.perform(post("/api/v1/users")
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(duplicate)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("Email already exists"));
	}

	@Test
	void adminCreate_rejectsWhenLegacyMixedCaseRowExists() throws Exception {
		String legacy = mixedCaseEmail("Legacy");
		runCommitted(() -> seedActiveUser(legacy));

		UserCreateRequest request = new UserCreateRequest();
		request.setEmail(legacy.toLowerCase());
		request.setDisplayName("Case IT");
		mockMvc.perform(post("/api/v1/users")
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("Email already exists"));
	}

	@Test
	void adminUpdate_changesEmailToLowercase_andRejectsOtherUsersEmailInAnyCase() throws Exception {
		User target = runCommitted(() -> seedActiveUser(uniqueEmail()));
		String other = mixedCaseEmail("Other");
		runCommitted(() -> seedActiveUser(other));

		String newEmail = mixedCaseEmail("Renamed");
		UserUpdateRequest update = new UserUpdateRequest();
		update.setEmail(newEmail);
		mockMvc.perform(put("/api/v1/users/" + target.getId())
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(update)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.email").value(newEmail.toLowerCase()));
		assertThat(userMapper.findById(target.getId()).getEmail()).isEqualTo(newEmail.toLowerCase());

		UserUpdateRequest clash = new UserUpdateRequest();
		clash.setEmail(other.toLowerCase());
		mockMvc.perform(put("/api/v1/users/" + target.getId())
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(clash)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.message").value("Email already exists"));
		assertThat(userMapper.findById(target.getId()).getEmail()).isEqualTo(newEmail.toLowerCase());
	}

	@Test
	void findByEmail_matchesLegacyMixedCaseRow_withAnyCaseAndWhitespace() {
		String legacy = mixedCaseEmail("Find");
		User seeded = runCommitted(() -> seedActiveUser(legacy));

		assertThat(userMapper.findByEmail(legacy).getId()).isEqualTo(seeded.getId());
		assertThat(userMapper.findByEmail("  " + shout(legacy) + " ").getId()).isEqualTo(seeded.getId());
		assertThat(userMapper.findByEmail(legacy.toLowerCase()).getId()).isEqualTo(seeded.getId());
		assertThat(userMapper.findAllByEmailIgnoreCase(legacy.toLowerCase())).extracting(User::getId)
				.containsExactly(seeded.getId());
		assertThat(userMapper.findByEmail("   ")).isNull();
	}

	@Test
	void findByEmail_twoRowsDifferingOnlyByCase_failsInsteadOfPicking() {
		String base = "it-dup-" + UUID.randomUUID() + "@example.com";
		String upperLocal = "it-DUP-" + base.substring("it-dup-".length());
		runCommitted(() -> {
			seedActiveUser(base);
			seedActiveUser(upperLocal);
		});

		assertThat(userMapper.findAllByEmailIgnoreCase(base)).hasSize(2);
		assertThatThrownBy(() -> userMapper.findByEmail(shout(base)))
				.isInstanceOf(AmbiguousEmailException.class)
				.satisfies(ex -> assertThat(((AmbiguousEmailException) ex).getMatches()).hasSize(2));
	}

	@Test
	void passwordLogin_byEmail_isCaseInsensitive() throws Exception {
		String legacy = mixedCaseEmail("Login");
		runCommitted(() -> {
			User user = seedActiveUser(legacy);
			seedPasswordCredential(user.getId(), PASSWORD);
		});

		mockMvc.perform(post("/api/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(login(shout(legacy)))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.accessToken").isNotEmpty());
		mockMvc.perform(post("/api/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(login(legacy.toLowerCase()))))
				.andExpect(status().isOk());
	}

	@Test
	void passwordLogin_ambiguousEmail_isRejectedAsUnauthorized() throws Exception {
		String base = "it-amb-" + UUID.randomUUID() + "@example.com";
		String upperLocal = "it-AMB-" + base.substring("it-amb-".length());
		runCommitted(() -> {
			User a = seedActiveUser(base);
			seedPasswordCredential(a.getId(), PASSWORD);
			User b = seedActiveUser(upperLocal);
			seedPasswordCredential(b.getId(), PASSWORD);
		});

		mockMvc.perform(post("/api/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(login(base))))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(40100));
	}

	private static LoginRequest login(String email) {
		LoginRequest request = new LoginRequest();
		request.setEmail(email);
		request.setPassword(PASSWORD);
		return request;
	}
}
