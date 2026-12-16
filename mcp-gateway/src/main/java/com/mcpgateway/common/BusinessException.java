package com.mcpgateway.common;

import lombok.Getter;

@Getter
public class BusinessException extends RuntimeException {

	private final int code;

	public BusinessException(int code, String message) {
		super(message);
		this.code = code;
	}

	public static BusinessException unauthorized(String message) {
		return new BusinessException(ErrorCodes.UNAUTHORIZED, message);
	}

	public static BusinessException forbidden(String message) {
		return new BusinessException(ErrorCodes.FORBIDDEN, message);
	}

	public static BusinessException badRequest(String message) {
		return new BusinessException(ErrorCodes.BAD_REQUEST, message);
	}

	public static BusinessException upstream(String message) {
		return new BusinessException(ErrorCodes.UPSTREAM, message);
	}

	public static BusinessException tooManyRequests(String message) {
		return new BusinessException(ErrorCodes.TOO_MANY_REQUESTS, message);
	}

	public static BusinessException serviceUnavailable(String message) {
		return new BusinessException(ErrorCodes.SERVICE_UNAVAILABLE, message);
	}
}
