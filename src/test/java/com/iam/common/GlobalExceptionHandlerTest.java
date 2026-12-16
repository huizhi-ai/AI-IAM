package com.iam.common;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

	private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

	@Test
	void handleBusiness_mapsUnauthorizedTo401() {
		ResponseEntity<ApiResponse<Object>> response = handler.handleBusiness(
				BusinessException.unauthorized("Not authenticated or token expired"));

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(response.getBody().getCode()).isEqualTo(ErrorCodes.UNAUTHORIZED);
	}

	@Test
	void handleBusiness_mapsForbiddenTo403() {
		ResponseEntity<ApiResponse<Object>> response = handler.handleBusiness(
				BusinessException.forbidden("Access denied"));

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void handleBusiness_mapsNotFoundTo404() {
		ResponseEntity<ApiResponse<Object>> response = handler.handleBusiness(
				BusinessException.notFound("Not found"));

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	void handleBusiness_mapsInUseAndBuiltinTo409() {
		ResponseEntity<ApiResponse<Object>> inUse = handler.handleBusiness(
				BusinessException.badRequest(ErrorCodes.RESOURCE_IN_USE, "仍被引用"));
		ResponseEntity<ApiResponse<Object>> builtin = handler.handleBusiness(
				BusinessException.badRequest(ErrorCodes.BUILTIN_PROTECTED, "系统内置"));

		assertThat(inUse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(inUse.getBody().getCode()).isEqualTo(ErrorCodes.RESOURCE_IN_USE);
		assertThat(builtin.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(builtin.getBody().getMessage()).isEqualTo("系统内置");
	}

	@Test
	void handleBusiness_withReason_putsReasonCodeInData() {
		ResponseEntity<ApiResponse<Object>> response = handler.handleBusiness(
				BusinessException.withReason(ErrorCodes.FORBIDDEN, "内置角色不能修改", "BUILTIN_ROLE_LOCKED"));

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(response.getBody().getCode()).isEqualTo(ErrorCodes.FORBIDDEN);
		assertThat(response.getBody().getData()).isEqualTo(java.util.Map.of("reasonCode", "BUILTIN_ROLE_LOCKED"));
	}

	@Test
	void handleBusiness_plainException_keepsDataNull() {
		ResponseEntity<ApiResponse<Object>> response = handler.handleBusiness(BusinessException.forbidden("Access denied"));

		assertThat(response.getBody().getData()).isNull();
	}

	@Test
	void handleBusiness_mapsConflictTo409() {
		ResponseEntity<ApiResponse<Object>> response = handler.handleBusiness(
				BusinessException.withReason(ErrorCodes.CONFLICT, "角色编码冲突", "ROLE_CODE_CONFLICT"));

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
	}

	@Test
	void handleValidation_joinsFieldMessages() throws NoSuchMethodException {
		BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "target");
		bindingResult.addError(new FieldError("target", "email", "email is required"));
		MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, bindingResult);

		ApiResponse<Void> response = handler.handleValidation(ex);

		assertThat(response.getCode()).isEqualTo(ErrorCodes.VALIDATION_FAILED);
		assertThat(response.getMessage()).contains("email is required");
	}

	@Test
	void handleDuplicateKey_returnsBadRequest() {
		ApiResponse<Void> response = handler.handleDuplicateKey(new DuplicateKeyException("dup"));

		assertThat(response.getCode()).isEqualTo(ErrorCodes.BAD_REQUEST);
	}

	@Test
	void handleException_returnsInternalError() {
		ApiResponse<Void> response = handler.handleException(new RuntimeException("boom"));

		assertThat(response.getCode()).isEqualTo(ErrorCodes.INTERNAL);
	}

	@Test
	void handleNoHandler_noResource_returns404WithNormalBody() {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/does-not-exist");

		ApiResponse<Void> response = handler.handleNoHandler(
				new NoResourceFoundException(HttpMethod.GET, "api/v1/does-not-exist"), request);

		assertThat(response.getCode()).isEqualTo(ErrorCodes.NOT_FOUND);
		assertThat(response.getMessage()).isEqualTo("Not found: /api/v1/does-not-exist");
	}

	@Test
	void handleNoHandler_noHandler_returns404WithNormalBody() {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/nope");

		ApiResponse<Void> response = handler.handleNoHandler(
				new NoHandlerFoundException("POST", "/nope", new HttpHeaders()), request);

		assertThat(response.getCode()).isEqualTo(ErrorCodes.NOT_FOUND);
	}

	@Test
	void handleNoHandler_isMappedTo404Status() throws NoSuchMethodException {
		ResponseStatus status = GlobalExceptionHandler.class
				.getMethod("handleNoHandler", Exception.class, jakarta.servlet.http.HttpServletRequest.class)
				.getAnnotation(ResponseStatus.class);

		assertThat(status.value()).isEqualTo(HttpStatus.NOT_FOUND);
	}
}
