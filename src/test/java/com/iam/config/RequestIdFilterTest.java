package com.iam.config;

import com.iam.common.RequestIds;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class RequestIdFilterTest {

	private final RequestIdFilter filter = new RequestIdFilter();

	@AfterEach
	void tearDown() {
		MDC.clear();
	}

	@Test
	void keepsIncomingHeaderAndClearsMdc() throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader(RequestIds.HEADER, "gw-trace-1");
		MockHttpServletResponse response = new MockHttpServletResponse();
		FilterChain chain = (req, res) -> assertThat(MDC.get(RequestIds.MDC_KEY)).isEqualTo("gw-trace-1");

		filter.doFilter(request, response, chain);

		assertThat(response.getHeader(RequestIds.HEADER)).isEqualTo("gw-trace-1");
		assertThat(MDC.get(RequestIds.MDC_KEY)).isNull();
	}

	@Test
	void generatesWhenMissing() throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest();
		MockHttpServletResponse response = new MockHttpServletResponse();
		FilterChain chain = (req, res) -> assertThat(MDC.get(RequestIds.MDC_KEY)).isNotBlank();

		filter.doFilter(request, response, chain);

		assertThat(response.getHeader(RequestIds.HEADER)).isNotBlank();
	}

	@Test
	void rejectsHeaderWithNewline() {
		assertThat(RequestIds.normalizeOrCreate("abc\nInjected")).isNotEqualTo("abc\nInjected");
		assertThat(RequestIds.normalizeOrCreate("  keep-me  ")).isEqualTo("keep-me");
	}
}
