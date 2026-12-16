package com.iam.common;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponseTest {

	@Test
	void ok_wrapsData() {
		ApiResponse<String> response = ApiResponse.ok("data");

		assertThat(response.getCode()).isZero();
		assertThat(response.getMessage()).isEqualTo("success");
		assertThat(response.getData()).isEqualTo("data");
	}

	@Test
	void fail_setsErrorFields() {
		ApiResponse<Void> response = ApiResponse.fail(40000, "bad request");

		assertThat(response.getCode()).isEqualTo(40000);
		assertThat(response.getMessage()).isEqualTo("bad request");
		assertThat(response.getData()).isNull();
	}
}
