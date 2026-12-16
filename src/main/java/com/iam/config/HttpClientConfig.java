package com.iam.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class HttpClientConfig {

	@Bean
	SimpleClientHttpRequestFactory httpClientRequestFactory() {
		SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
		factory.setConnectTimeout(10_000);
		factory.setReadTimeout(30_000);
		return factory;
	}

	@Bean
	RestClient httpRestClient(SimpleClientHttpRequestFactory httpClientRequestFactory) {
		return RestClient.builder()
				.requestFactory(httpClientRequestFactory)
				.build();
	}
}
