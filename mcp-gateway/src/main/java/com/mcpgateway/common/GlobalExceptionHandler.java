package com.mcpgateway.common;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(BusinessException.class)
	public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException ex) {
		HttpStatus status = HttpStatus.BAD_REQUEST;
		if (ex.getCode() == ErrorCodes.UNAUTHORIZED) {
			status = HttpStatus.UNAUTHORIZED;
		}
		else if (ex.getCode() == ErrorCodes.FORBIDDEN) {
			status = HttpStatus.FORBIDDEN;
		}
		else if (ex.getCode() == ErrorCodes.TOO_MANY_REQUESTS) {
			status = HttpStatus.TOO_MANY_REQUESTS;
		}
		else if (ex.getCode() == ErrorCodes.UPSTREAM) {
			status = HttpStatus.BAD_GATEWAY;
		}
		else if (ex.getCode() == ErrorCodes.SERVICE_UNAVAILABLE) {
			status = HttpStatus.SERVICE_UNAVAILABLE;
		}
		return ResponseEntity.status(status).body(ApiResponse.fail(ex.getCode(), ex.getMessage()));
	}

	@ExceptionHandler(Exception.class)
	@ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
	public ApiResponse<Void> handleException(Exception ex) {
		return ApiResponse.fail(ErrorCodes.INTERNAL, "Internal server error");
	}
}
