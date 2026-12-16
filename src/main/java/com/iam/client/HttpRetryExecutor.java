package com.iam.client;

import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;

import java.util.function.Supplier;

@Component
public class HttpRetryExecutor {

	private static final int MAX_ATTEMPTS = 3;
	private static final long INITIAL_DELAY_MS = 200L;

	public <T> T execute(String operationName, Supplier<T> action) {
		RuntimeException lastFailure = null;
		for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
			if (attempt > 1) {
				sleep(INITIAL_DELAY_MS * (1L << (attempt - 2)));
			}
			try {
				return action.get();
			}
			catch (HttpStatusCodeException ex) {
				lastFailure = new RuntimeException(ex);
				if (!ex.getStatusCode().is5xxServerError()) {
					throw ex;
				}
			}
			catch (RestClientException ex) {
				lastFailure = new RuntimeException(ex);
			}
		}
		throw new RuntimeException(operationName + " failed after " + MAX_ATTEMPTS + " attempt(s)", lastFailure);
	}

	private static void sleep(long millis) {
		if (millis <= 0) {
			return;
		}
		try {
			Thread.sleep(millis);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new RuntimeException("Retry sleep interrupted", ex);
		}
	}
}
