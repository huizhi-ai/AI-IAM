package com.iam.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.iam.common.BusinessException;
import com.iam.common.RequestMeta;
import com.iam.config.IamProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 登录防爆破与账号状态查询限流器（基于滑动窗口 + 临时锁定）。
 */
@Slf4j
@Component
public class LoginAttemptGuard {

	private final IamProperties iamProperties;
	private final Ticker ticker;
	private volatile Cache<String, AttemptWindow> accountFailures;
	private volatile Cache<String, AttemptWindow> ipFailures;
	private volatile Cache<String, AttemptWindow> accountStatusRate;

	@Autowired
	public LoginAttemptGuard(IamProperties iamProperties) {
		this(iamProperties, Ticker.systemTicker());
	}

	LoginAttemptGuard(IamProperties iamProperties, Ticker ticker) {
		this.iamProperties = iamProperties;
		this.ticker = ticker != null ? ticker : Ticker.systemTicker();
	}

	public void checkLoginAllowed(String accountKey) {
		IamProperties.LoginGuardSettings settings = settings();
		if (settings.getMaxFailedAttempts() <= 0) {
			return;
		}
		String normalized = normalizeAccount(accountKey);
		String ip = clientIp(settings);
		Instant now = now();
		if (normalized != null) {
			AttemptWindow window = accountCache(settings).getIfPresent(normalized);
			if (window != null && window.lockedUntil != null && window.lockedUntil.isAfter(now)) {
				throw BusinessException.tooManyRequests("登录失败次数过多，请稍后再试");
			}
		}
		if (ip != null && settings.getMaxIpFailedAttempts() > 0) {
			AttemptWindow ipWindow = ipCache(settings).getIfPresent(ip);
			if (ipWindow != null && ipWindow.lockedUntil != null && ipWindow.lockedUntil.isAfter(now)) {
				throw BusinessException.tooManyRequests("当前网络登录失败次数过多，请稍后再试");
			}
		}
	}

	public void recordLoginFailure(String accountKey) {
		IamProperties.LoginGuardSettings settings = settings();
		int max = settings.getMaxFailedAttempts();
		if (max <= 0) {
			return;
		}
		Instant now = now();
		Duration lockDuration = Duration.ofMinutes(Math.max(1, settings.getLockMinutes()));
		String normalized = normalizeAccount(accountKey);
		if (normalized != null) {
			Cache<String, AttemptWindow> cache = accountCache(settings);
			AttemptWindow window = cache.get(normalized, k -> new AttemptWindow(now));
			if (window != null) {
				int count = window.count.incrementAndGet();
				if (count >= max) {
					window.lockedUntil = now.plus(lockDuration);
					// 重新 put 刷新 Caffeine expireAfterWrite，确保窗口末尾触发也能锁满 lockMinutes
					cache.put(normalized, window);
					log.warn("Account login temporarily locked: accountHash={} failures={}", normalized.hashCode(), count);
				}
			}
		}
		int ipMax = settings.getMaxIpFailedAttempts();
		String ip = ipMax > 0 ? clientIp(settings) : null;
		if (ip != null) {
			Cache<String, AttemptWindow> cache = ipCache(settings);
			AttemptWindow ipWindow = cache.get(ip, k -> new AttemptWindow(now));
			if (ipWindow != null && ipWindow.count.incrementAndGet() >= ipMax) {
				ipWindow.lockedUntil = now.plus(lockDuration);
				cache.put(ip, ipWindow);
				log.warn("IP login temporarily throttled: ip={} failures={}", ip, ipWindow.count.get());
			}
		}
	}

	public void clearLoginFailures(String accountKey) {
		String normalized = normalizeAccount(accountKey);
		if (normalized != null) {
			accountCache(settings()).invalidate(normalized);
		}
	}

	public void checkAccountStatusRateLimit() {
		IamProperties.LoginGuardSettings settings = settings();
		int maxPerMin = settings.getAccountStatusMaxPerMinute();
		if (maxPerMin <= 0) {
			return;
		}
		String ip = clientIp(settings);
		String key = ip != null ? ip : "unknown";
		AttemptWindow window = statusCache().get(key, k -> new AttemptWindow(now()));
		if (window != null && window.count.incrementAndGet() > maxPerMin) {
			throw BusinessException.tooManyRequests("请求过于频繁，请稍后再试");
		}
	}

	private Instant now() {
		return Instant.ofEpochSecond(0, ticker.read());
	}

	private static String clientIp(IamProperties.LoginGuardSettings settings) {
		return normalizeIp(RequestMeta.trustedClientIp(settings.getTrustedProxies()));
	}

	private IamProperties.LoginGuardSettings settings() {
		IamProperties.LoginGuardSettings cfg = iamProperties != null ? iamProperties.getLoginGuard() : null;
		return cfg != null ? cfg : new IamProperties.LoginGuardSettings();
	}

	private Cache<String, AttemptWindow> accountCache(IamProperties.LoginGuardSettings settings) {
		if (accountFailures == null) {
			synchronized (this) {
				if (accountFailures == null) {
					int ttl = Math.max(settings.getWindowMinutes(), settings.getLockMinutes());
					accountFailures = Caffeine.newBuilder()
							.ticker(ticker)
							.expireAfterWrite(Duration.ofMinutes(Math.max(1, ttl)))
							.maximumSize(50_000)
							.build();
				}
			}
		}
		return accountFailures;
	}

	private Cache<String, AttemptWindow> ipCache(IamProperties.LoginGuardSettings settings) {
		if (ipFailures == null) {
			synchronized (this) {
				if (ipFailures == null) {
					int ttl = Math.max(settings.getWindowMinutes(), settings.getLockMinutes());
					ipFailures = Caffeine.newBuilder()
							.ticker(ticker)
							.expireAfterWrite(Duration.ofMinutes(Math.max(1, ttl)))
							.maximumSize(50_000)
							.build();
				}
			}
		}
		return ipFailures;
	}

	private Cache<String, AttemptWindow> statusCache() {
		if (accountStatusRate == null) {
			synchronized (this) {
				if (accountStatusRate == null) {
					accountStatusRate = Caffeine.newBuilder()
							.ticker(ticker)
							.expireAfterWrite(Duration.ofMinutes(1))
							.maximumSize(50_000)
							.build();
				}
			}
		}
		return accountStatusRate;
	}

	private static String normalizeAccount(String raw) {
		if (!StringUtils.hasText(raw)) {
			return null;
		}
		return raw.trim().toLowerCase(Locale.ROOT);
	}

	private static String normalizeIp(String ip) {
		return StringUtils.hasText(ip) ? ip.trim() : null;
	}

	private static final class AttemptWindow {
		private final AtomicInteger count = new AtomicInteger(0);
		private volatile Instant lockedUntil;

		private AttemptWindow(Instant createdAt) {
		}
	}
}
