package com.iam.dto;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AssignPermissionsRequestTest {

	private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

	@Test
	void emptyList_isAllowed_toClearDirectPermissions() {
		AssignPermissionsRequest request = new AssignPermissionsRequest();
		request.setPermissionCodes(List.of());

		assertThat(validator.validate(request)).isEmpty();
	}

	@Test
	void missingList_isStillRejected() {
		assertThat(validator.validate(new AssignPermissionsRequest()))
				.extracting(v -> v.getMessage())
				.containsExactly("permissionCodes is required");
	}
}
