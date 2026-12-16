package com.mcpgateway.common;

import org.slf4j.MDC;
import org.springframework.util.StringUtils;

import java.util.UUID;

/** 全链路 X-Request-Id；APISIX 写入，本服务打进 MDC 并回传给 IAM。 */
public final class RequestIds {

	public static final String HEADER = "X-Request-Id";
	public static final String MDC_KEY = "requestId";
	private static final int MAX_LENGTH = 128;

	private RequestIds() {
	}

	public static String current() {
		return MDC.get(MDC_KEY);
	}

	public static String currentOrEmpty() {
		String id = current();
		return id == null ? "" : id;
	}

	public static String normalizeOrCreate(String incoming) {
		if (!StringUtils.hasText(incoming)) {
			return UUID.randomUUID().toString();
		}
		String value = incoming.trim();
		if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
			return UUID.randomUUID().toString();
		}
		if (value.length() > MAX_LENGTH) {
			return value.substring(0, MAX_LENGTH);
		}
		return value;
	}
}
