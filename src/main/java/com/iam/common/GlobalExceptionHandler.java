package com.iam.common;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(BusinessException.class)
	public ResponseEntity<ApiResponse<Object>> handleBusiness(BusinessException ex) {
		HttpStatus status = resolveStatus(ex.getCode());
		if (status.is5xxServerError()) {
			log.error("BusinessException code={} message={}", ex.getCode(), ex.getMessage(), ex);
		}
		else {
			log.warn("BusinessException code={} message={}", ex.getCode(), ex.getMessage());
		}
		return ResponseEntity.status(status).body(new ApiResponse<>(ex.getCode(), ex.getMessage(), ex.getData()));
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	public ApiResponse<Void> handleValidation(MethodArgumentNotValidException ex) {
		String message = ex.getBindingResult().getFieldErrors().stream()
				.map(FieldError::getDefaultMessage)
				.collect(Collectors.joining("; "));
		log.warn("Validation failed: {}", message);
		return ApiResponse.fail(ErrorCodes.VALIDATION_FAILED, message);
	}

	@ExceptionHandler(DuplicateKeyException.class)
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	public ApiResponse<Void> handleDuplicateKey(DuplicateKeyException ex) {
		log.warn("Duplicate key: {}", ex.getMostSpecificCause().getMessage());
		return ApiResponse.fail(ErrorCodes.BAD_REQUEST, "Resource already exists or unique constraint violated");
	}

	/**
	 * 不存在的路径：Spring Boot 3.2+ 由静态资源处理器抛 {@link NoResourceFoundException}，开启
	 * throw-exception-if-no-handler-found 时是 {@link NoHandlerFoundException}。以前落到下面的 Exception 兜底变成 500，
	 * 这里按普通错误体返回 404，只记 warn（方法 + 路径），不打堆栈。
	 */
	@ExceptionHandler({ NoResourceFoundException.class, NoHandlerFoundException.class })
	@ResponseStatus(HttpStatus.NOT_FOUND)
	public ApiResponse<Void> handleNoHandler(Exception ex, HttpServletRequest request) {
		String method = request != null ? request.getMethod() : null;
		String path = request != null ? request.getRequestURI() : null;
		log.warn("No handler or resource for {} {} -> 404 ({})", method, path, ex.getClass().getSimpleName());
		return ApiResponse.fail(ErrorCodes.NOT_FOUND, "Not found: " + (path != null ? path : ""));
	}

	@ExceptionHandler(Exception.class)
	@ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
	public ApiResponse<Void> handleException(Exception ex) {
		log.error("Unhandled exception", ex);
		return ApiResponse.fail(ErrorCodes.INTERNAL, "Internal server error");
	}

	private static HttpStatus resolveStatus(int code) {
		if (code >= 40100 && code < 40200) {
			return HttpStatus.UNAUTHORIZED;
		}
		if (code >= 40300 && code < 40400) {
			return HttpStatus.FORBIDDEN;
		}
		if (code == ErrorCodes.NOT_FOUND) {
			return HttpStatus.NOT_FOUND;
		}
		if (code >= 40900 && code < 41000) {
			return HttpStatus.CONFLICT;
		}
		if (code >= 42900 && code < 43000) {
			return HttpStatus.TOO_MANY_REQUESTS;
		}
		if (code >= 50000 && code < 60000) {
			return HttpStatus.INTERNAL_SERVER_ERROR;
		}
		return HttpStatus.BAD_REQUEST;
	}
}
