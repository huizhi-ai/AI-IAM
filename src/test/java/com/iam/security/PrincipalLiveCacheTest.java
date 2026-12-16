package com.iam.security;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class PrincipalLiveCacheTest {

	@Test
	void userStatus_hitsLoaderOnceWithinTtl() {
		PrincipalLiveCache cache = new PrincipalLiveCache();
		UUID userId = UUID.randomUUID();
		AtomicInteger loads = new AtomicInteger();
		cache.userStatus(userId, () -> {
			loads.incrementAndGet();
			return "ACTIVE";
		});
		assertThat(cache.userStatus(userId, () -> {
			loads.incrementAndGet();
			return "DISABLED";
		})).isEqualTo("ACTIVE");
		assertThat(loads.get()).isEqualTo(1);
	}

	@Test
	void invalidateUser_forcesReload() {
		PrincipalLiveCache cache = new PrincipalLiveCache();
		UUID userId = UUID.randomUUID();
		cache.userStatus(userId, () -> "ACTIVE");
		cache.invalidateUser(userId);
		assertThat(cache.userStatus(userId, () -> "DISABLED")).isEqualTo("DISABLED");
	}
}
