package com.mcpgateway.config;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/** 构建带连接池（JDK HttpClient）与明确 connect/read 超时的 RestClient，防止下游抖动拖垮线程。 */
public final class McpHttpClients {

	private McpHttpClients() {
	}

	public static RestClient create(McpProperties properties) {
		int connectMs = properties != null && properties.getHttpConnectTimeoutMs() > 0
				? properties.getHttpConnectTimeoutMs()
				: 3000;
		int readMs = properties != null && properties.getHttpReadTimeoutMs() > 0
				? properties.getHttpReadTimeoutMs()
				: 15000;
		HttpClient jdkClient = HttpClient.newBuilder()
				.version(HttpClient.Version.HTTP_1_1)
				.connectTimeout(Duration.ofMillis(connectMs))
				.build();
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(jdkClient);
		factory.setReadTimeout(Duration.ofMillis(readMs));
		return RestClient.builder().requestFactory(factory).build();
	}
}
