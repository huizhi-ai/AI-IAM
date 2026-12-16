package com.iam.integration;

import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 不存在的路径返回 404 + 普通错误体（以前被 Exception 兜底成 500）。 */
class NotFoundPathIT extends AbstractIntegrationTest {

	@Test
	void unknownPathOutsideApi_returns404() throws Exception {
		mockMvc.perform(get("/definitely-not-a-real-path"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value(40400))
				.andExpect(jsonPath("$.message").value("Not found: /definitely-not-a-real-path"));
	}

	@Test
	void unknownApiPath_withValidToken_returns404() throws Exception {
		mockMvc.perform(get("/api/v1/definitely-not-a-real-endpoint")
						.header("Authorization", "Bearer " + platformAdminToken()))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value(40400));
		mockMvc.perform(post("/api/v1/definitely-not-a-real-endpoint")
						.header("Authorization", "Bearer " + platformAdminToken()))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value(40400));
	}
}
