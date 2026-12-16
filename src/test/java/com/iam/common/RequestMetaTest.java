package com.iam.common;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThat;

class RequestMetaTest {

	@AfterEach
	void clear() {
		RequestContextHolder.resetRequestAttributes();
	}

	private static void bind(MockHttpServletRequest request) {
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
	}

	@Test
	void ip_usesFirstForwardedFor() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("X-Forwarded-For", " 1.2.3.4 , 10.0.0.1");
		bind(request);

		assertThat(RequestMeta.ip()).isEqualTo("1.2.3.4");
	}

	@Test
	void ip_truncatesOverlongClientControlledValueToColumnWidth() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("X-Forwarded-For", "10." + "9".repeat(77));
		bind(request);

		assertThat(RequestMeta.ip()).hasSize(RequestMeta.MAX_IP_LENGTH).startsWith("10.999");
	}

	@Test
	void ip_nullWithoutRequest() {
		assertThat(RequestMeta.ip()).isNull();
	}

	@Test
	void trustedClientIp_ignoresSpoofedXffFromUntrustedRemoteAddr() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setRemoteAddr("198.51.100.77");
		request.addHeader("X-Forwarded-For", "1.2.3.4");
		bind(request);

		assertThat(RequestMeta.trustedClientIp("127.0.0.0/8,::1/128,172.16.0.0/12"))
				.isEqualTo("198.51.100.77");
	}

	@Test
	void trustedClientIp_picksRightmostUntrustedAddressBehindProxies() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setRemoteAddr("172.18.0.2");
		request.addHeader("X-Forwarded-For", "8.8.8.8, 203.0.113.9, 10.1.2.3");
		bind(request);

		assertThat(RequestMeta.trustedClientIp("127.0.0.0/8,::1/128,172.16.0.0/12,10.0.0.0/8"))
				.isEqualTo("203.0.113.9");
	}
}
