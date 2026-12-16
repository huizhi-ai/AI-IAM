package com.iam.integration;

import com.iam.domain.User;
import com.iam.dto.ConfirmPasswordRequest;
import com.iam.dto.LoginRequest;
import com.iam.dto.SendCodeRequest;
import com.iam.mapper.CredentialMapper;
import com.iam.service.EmailVerificationStore;
import com.iam.service.VerificationPurpose;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerIT extends AbstractIntegrationTest {

	private static final String PASSWORD = "password123";

	@Autowired
	private EmailVerificationStore verificationStore;

	@Autowired
	private CredentialMapper credentialMapper;

	@Test
	void loginAndMe_withSeededUser() throws Exception {
		String email = uniqueEmail();
		runCommitted(() -> {
			User user = seedActiveUser(email);
			seedPasswordCredential(user.getId(), PASSWORD);
		});

		MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(loginRequest(email, PASSWORD))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data.accessToken").isNotEmpty())
				.andReturn();

		String token = objectMapper.readTree(loginResult.getResponse().getContentAsString())
				.path("data").path("accessToken").asText();

		mockMvc.perform(get("/api/v1/auth/me")
						.header("Authorization", "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data.email").value(email));
	}

	@Test
	void login_withWrongPassword_returnsUnauthorized() throws Exception {
		String email = uniqueEmail();
		runCommitted(() -> {
			User user = seedActiveUser(email);
			seedPasswordCredential(user.getId(), PASSWORD);
		});

		mockMvc.perform(post("/api/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(loginRequest(email, "wrong-password"))))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(40100));
	}

	@Test
	void activationConfirm_thenLogin() throws Exception {
		String email = uniqueEmail();
		String code = "123456";
		runCommitted(() -> {
			seedActiveUser(email);
			OffsetDateTime now = OffsetDateTime.now();
			verificationStore.save(
					email,
					VerificationPurpose.ACTIVATION,
					passwordEncoder.encode(code),
					now.plusMinutes(10),
					now);
		});

		ConfirmPasswordRequest confirm = new ConfirmPasswordRequest();
		confirm.setEmail(email);
		confirm.setCode(code);
		confirm.setNewPassword(PASSWORD);
		confirm.setConfirmPassword(PASSWORD);

		mockMvc.perform(post("/api/v1/auth/activation/confirm")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(confirm)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0));

		User user = userMapper.findByEmail(email);
		assertThat(credentialMapper.findByUserIdAndType(user.getId(), "PASSWORD")).isNotNull();

		mockMvc.perform(post("/api/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(loginRequest(email, PASSWORD))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.accessToken").isNotEmpty());
	}

	@Test
	void me_withoutToken_returnsUnauthorized() throws Exception {
		mockMvc.perform(get("/api/v1/auth/me"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(40100));
	}

	@Test
	void sendActivationCode_forUnactivatedUser() throws Exception {
		String email = uniqueEmail();
		runCommitted(() -> seedActiveUser(email));

		SendCodeRequest request = new SendCodeRequest();
		request.setEmail(email);

		mockMvc.perform(post("/api/v1/auth/activation/send-code")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0));
	}

	@Test
	void passwordResetConfirm_thenLoginWithNewPassword() throws Exception {
		String email = uniqueEmail();
		String oldPassword = PASSWORD;
		String newPassword = "new-password456";
		String code = "654321";
		runCommitted(() -> {
			User user = seedActiveUser(email);
			seedPasswordCredential(user.getId(), oldPassword);
			OffsetDateTime now = OffsetDateTime.now();
			verificationStore.save(
					email,
					VerificationPurpose.PASSWORD_RESET,
					passwordEncoder.encode(code),
					now.plusMinutes(10),
					now);
		});

		ConfirmPasswordRequest confirm = new ConfirmPasswordRequest();
		confirm.setEmail(email);
		confirm.setCode(code);
		confirm.setNewPassword(newPassword);
		confirm.setConfirmPassword(newPassword);

		mockMvc.perform(post("/api/v1/auth/password-reset/confirm")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(confirm)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0));

		mockMvc.perform(post("/api/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(loginRequest(email, newPassword))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.accessToken").isNotEmpty());

		mockMvc.perform(post("/api/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(loginRequest(email, oldPassword))))
				.andExpect(status().isUnauthorized());
	}

	private static LoginRequest loginRequest(String email, String password) {
		LoginRequest request = new LoginRequest();
		request.setEmail(email);
		request.setPassword(password);
		return request;
	}
}
