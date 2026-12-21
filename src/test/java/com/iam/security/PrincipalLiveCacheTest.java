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

	@Test
	void productAccess_hitsLoaderOnceWithinTtl() {
		PrincipalLiveCache cache = new PrincipalLiveCache();
		UUID tenantId = UUID.randomUUID();
		UUID userId = UUID.randomUUID();
		AtomicInteger loads = new AtomicInteger();
		assertThat(cache.productAccess(tenantId, userId, "notes", () -> {
			loads.incrementAndGet();
			return true;
		})).isTrue();
		assertThat(cache.productAccess(tenantId, userId, "notes", () -> {
			loads.incrementAndGet();
			return false;
		})).isTrue();
		assertThat(loads.get()).isEqualTo(1);
	}

	@Test
	void productAccess_cachesNegativeAndSeparatesTenantOnlyKey() {
		PrincipalLiveCache cache = new PrincipalLiveCache();
		UUID tenantId = UUID.randomUUID();
		AtomicInteger loads = new AtomicInteger();
		assertThat(cache.productAccess(tenantId, null, "demo", () -> {
			loads.incrementAndGet();
			return false;
		})).isFalse();
		assertThat(cache.productAccess(tenantId, null, "demo", () -> {
			loads.incrementAndGet();
			return true;
		})).isFalse();
		assertThat(cache.productAccess(tenantId, UUID.randomUUID(), "demo", () -> {
			loads.incrementAndGet();
			return true;
		})).isTrue();
		assertThat(loads.get()).isEqualTo(2);
	}

	@Test
	void invalidateProductAccess_clearsTenantAppAndLeavesOtherApps() {
		PrincipalLiveCache cache = new PrincipalLiveCache();
		UUID tenantId = UUID.randomUUID();
		UUID userId = UUID.randomUUID();
		cache.productAccess(tenantId, null, "notes", () -> true);
		cache.productAccess(tenantId, userId, "notes", () -> true);
		cache.productAccess(tenantId, userId, "desk", () -> true);

		cache.invalidateProductAccess(tenantId, null, "notes");

		AtomicInteger loads = new AtomicInteger();
		cache.productAccess(tenantId, null, "notes", () -> {
			loads.incrementAndGet();
			return false;
		});
		cache.productAccess(tenantId, userId, "notes", () -> {
			loads.incrementAndGet();
			return false;
		});
		assertThat(cache.productAccess(tenantId, userId, "desk", () -> {
			loads.incrementAndGet();
			return false;
		})).isTrue();
		assertThat(loads.get()).isEqualTo(2);
	}
}
