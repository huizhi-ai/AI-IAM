package com.iam.controller;

import com.iam.common.GlobalExceptionHandler;
import com.iam.config.IamProperties;
import com.iam.dto.AuditEventResponse;
import com.iam.dto.LoginRequest;
import com.iam.dto.LoginResponse;
import com.iam.dto.RefreshRequest;
import com.iam.mapper.AuditEventMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.service.AuthService;
import com.iam.service.DingTalkSsoService;
import com.iam.service.FxiaokeSsoService;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class SecurityAuditAndCookieControllerTest {

	@Mock
	private AuthService authService;
	@Mock
	private FxiaokeSsoService fxiaokeSsoService;
	@Mock
	private DingTalkSsoService dingTalkSsoService;
	@Mock
	private AuditEventMapper auditEventMapper;
	@Mock
	private PlatformAdminAuthorization authorization;

	@Test
	void authController_setsAndUsesAndClearsHttpOnlyRefreshCookie() throws Exception {
		IamProperties props = new IamProperties();
		AuthController controller = new AuthController(authService, fxiaokeSsoService, dingTalkSsoService);
		org.springframework.test.util.ReflectionTestUtils.setField(controller, "iamProperties", props);

		MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
				.setControllerAdvice(new GlobalExceptionHandler())
				.build();

		when(authService.login(any(LoginRequest.class)))
				.thenReturn(new LoginResponse("access-1", "refresh-1", 1800L, null));

		MvcResult loginResult = mvc.perform(post("/api/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"email\":\"user@example.com\",\"password\":\"secret\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.accessToken").value("access-1"))
				.andExpect(jsonPath("$.data.refreshCookieIssued").value(true))
				.andReturn();

		String setCookie = loginResult.getResponse().getHeader("Set-Cookie");
		assertThat(setCookie)
				.contains("iam_refresh_token=refresh-1")
				.contains("HttpOnly")
				.contains("Path=/")
				.contains("SameSite=Lax");

		when(authService.refresh(any(RefreshRequest.class)))
				.thenReturn(new LoginResponse("access-2", "refresh-2", 1800L, null));

		MvcResult refreshResult = mvc.perform(post("/api/v1/auth/refresh")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}")
						.cookie(new MockCookie("iam_refresh_token", "refresh-from-cookie")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.accessToken").value("access-2"))
				.andReturn();

		ArgumentCaptor<RefreshRequest> refreshCaptor = ArgumentCaptor.forClass(RefreshRequest.class);
		verify(authService).refresh(refreshCaptor.capture());
		assertThat(refreshCaptor.getValue().getRefreshToken()).isEqualTo("refresh-from-cookie");
		assertThat(refreshResult.getResponse().getHeader("Set-Cookie"))
				.contains("iam_refresh_token=refresh-2");

		MvcResult logoutResult = mvc.perform(post("/api/v1/auth/logout")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}")
						.cookie(new MockCookie("iam_refresh_token", "refresh-2")))
				.andExpect(status().isOk())
				.andReturn();

		assertThat(logoutResult.getResponse().getHeader("Set-Cookie"))
				.contains("iam_refresh_token=")
				.contains("Max-Age=0");

		// Cross-origin cookie refresh without body must return 403 and NOT clear victim cookie
		MvcResult csrfBlocked = mvc.perform(post("/api/v1/auth/refresh")
						.header("Origin", "https://evil.example.com")
						.header("Host", "iam.demo.com")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{}")
						.cookie(new MockCookie("iam_refresh_token", "refresh-2")))
				.andExpect(status().isForbidden())
				.andReturn();
		assertThat(csrfBlocked.getResponse().getHeader("Set-Cookie")).isNull();
	}

	@Test
	void auditEventAndMcpToolCallControllers_returnExpectedPayloads() throws Exception {
		AuditEventResponse row = new AuditEventResponse();
		row.setId(1L);
		row.setTenantId(TestFixtures.TENANT_ID);
		row.setEventType("TOKEN_REUSE_DETECTED");
		row.setSuccess(false);
		when(auditEventMapper.findRecent(eq(TestFixtures.TENANT_ID), eq("TOKEN_REUSE_DETECTED"), eq(false), eq(20), eq(0)))
				.thenReturn(List.of(row));
		when(auditEventMapper.countRecent(TestFixtures.TENANT_ID, "TOKEN_REUSE_DETECTED", false))
				.thenReturn(1L);

		AuditEventController auditCtrl = new AuditEventController(auditEventMapper, authorization);
		McpToolCallAuditController mcpCtrl = new McpToolCallAuditController(new IamProperties(), authorization);

		MockMvc mvc = MockMvcBuilders.standaloneSetup(auditCtrl, mcpCtrl)
				.setControllerAdvice(new GlobalExceptionHandler())
				.build();

		mvc.perform(get("/api/v1/audit-events")
						.param("tenantId", TestFixtures.TENANT_ID.toString())
						.param("eventType", "TOKEN_REUSE_DETECTED")
						.param("success", "false")
						.param("limit", "20"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.total").value(1))
				.andExpect(jsonPath("$.data[0].eventType").value("TOKEN_REUSE_DETECTED"));

		when(authorization.isPlatformAdmin()).thenReturn(true);
		mvc.perform(get("/api/v1/mcp-audit/tool-calls"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.configured").value(false))
				.andExpect(jsonPath("$.data.items").isArray());
	}
}
