package com.iam.common;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BusinessExceptionTest {

	@Test
	void factoryMethods_setExpectedCodes() {
		assertThat(BusinessException.badRequest("x").getCode()).isEqualTo(ErrorCodes.BAD_REQUEST);
		assertThat(BusinessException.badRequest(40041, "x").getCode()).isEqualTo(40041);
		assertThat(BusinessException.unauthorized("x").getCode()).isEqualTo(ErrorCodes.UNAUTHORIZED);
		assertThat(BusinessException.forbidden("x").getCode()).isEqualTo(ErrorCodes.FORBIDDEN);
		assertThat(BusinessException.notFound("x").getCode()).isEqualTo(ErrorCodes.NOT_FOUND);
		assertThat(BusinessException.conflict("x").getCode()).isEqualTo(ErrorCodes.CONFLICT);
		assertThat(BusinessException.conflict(ErrorCodes.EXTERNAL_ID_MAPPING_CONFLICT, "x").getCode())
				.isEqualTo(40903);
	}

	@Test
	void messageIsPreserved() {
		BusinessException ex = BusinessException.notFound("User not found");

		assertThat(ex.getMessage()).isEqualTo("User not found");
	}
}
