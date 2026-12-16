package com.mcpgateway.common;

public final class ErrorCodes {

	private ErrorCodes() {
	}

	public static final int BAD_REQUEST = 40000;
	public static final int UNAUTHORIZED = 40100;
	public static final int FORBIDDEN = 40300;
	public static final int NOT_FOUND = 40400;
	public static final int TOO_MANY_REQUESTS = 42900;
	public static final int UPSTREAM = 50200;
	public static final int SERVICE_UNAVAILABLE = 50300;
	public static final int INTERNAL = 50000;
}
