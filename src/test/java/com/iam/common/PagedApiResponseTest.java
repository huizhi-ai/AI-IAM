package com.iam.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PagedApiResponseTest {

	@Test
	void ok_keepsApiResponseShape_andAddsTotal() throws Exception {
		PagedApiResponse<List<String>> response = PagedApiResponse.ok(List.of("a", "b"), 57);

		JsonNode json = new ObjectMapper().valueToTree(response);

		assertThat(json.get("code").asInt()).isZero();
		assertThat(json.get("message").asText()).isEqualTo("success");
		assertThat(json.get("data").isArray()).isTrue();
		assertThat(json.get("data")).hasSize(2);
		assertThat(json.get("total").asLong()).isEqualTo(57L);
		assertThat(response).isInstanceOf(ApiResponse.class);
	}
}
