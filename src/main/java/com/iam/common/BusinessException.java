package com.iam.common;

import lombok.Getter;

@Getter
public class BusinessException extends RuntimeException {

	private final int code;
	/** 可选的结构化错误详情，原样放进响应体的 {@code data}（如委托接口的 {@code reasonCode}）。 */
	private final transient Object data;

	public BusinessException(int code, String message) {
		this(code, message, null);
	}

	public BusinessException(int code, String message, Object data) {
		super(message);
		this.code = code;
		this.data = data;
	}

	/** 带机器可读原因码的业务异常：响应体 {@code data = {"reasonCode": "..."}}。 */
	public static BusinessException withReason(int code, String message, String reasonCode) {
		return new BusinessException(code, message, java.util.Map.of("reasonCode", reasonCode));
	}

	public static BusinessException badRequest(String message) {
		return new BusinessException(ErrorCodes.BAD_REQUEST, message);
	}

	public static BusinessException badRequest(int code, String message) {
		return new BusinessException(code, message);
	}

	public static BusinessException unauthorized(String message) {
		return new BusinessException(ErrorCodes.UNAUTHORIZED, message);
	}

	public static BusinessException ssoFailed(String message) {
		return new BusinessException(ErrorCodes.SSO_LOGIN_FAILED, message);
	}

	public static BusinessException forbidden(String message) {
		return new BusinessException(ErrorCodes.FORBIDDEN, message);
	}

	public static BusinessException notFound(String message) {
		return new BusinessException(ErrorCodes.NOT_FOUND, message);
	}

	public static BusinessException conflict(String message) {
		return new BusinessException(ErrorCodes.CONFLICT, message);
	}

	public static BusinessException conflict(int code, String message) {
		return new BusinessException(code, message);
	}

	public static BusinessException tooManyRequests(String message) {
		return new BusinessException(ErrorCodes.TOO_MANY_REQUESTS, message);
	}
}
