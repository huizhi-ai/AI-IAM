package com.mcpgateway.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mcpgateway.common.BusinessException;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 管理 MCP SSE 长连接会话（支持 2024-11-05 HTTP+SSE 与 2025-03-26 Streamable HTTP GET 流）。
 */
@Slf4j
@Component
public class McpSseSessionRegistry {

	private static final long SSE_TIMEOUT_MS = 30L * 60L * 1000L;
	private static final int DEFAULT_MAX_SESSIONS = 2000;
	private static final int DEFAULT_MAX_SESSIONS_PER_OWNER = 20;

	private final int maxSessions;
	private final int maxSessionsPerOwner;
	private final Map<String, SessionEntry> sessions = new ConcurrentHashMap<>();
	private final ScheduledExecutorService heartbeatExecutor;

	public McpSseSessionRegistry() {
		this(DEFAULT_MAX_SESSIONS, DEFAULT_MAX_SESSIONS_PER_OWNER);
	}

	McpSseSessionRegistry(int maxSessions, int maxSessionsPerOwner) {
		this.maxSessions = Math.max(1, maxSessions);
		this.maxSessionsPerOwner = Math.max(1, maxSessionsPerOwner);
		this.heartbeatExecutor = Executors.newScheduledThreadPool(2, r -> {
			Thread t = new Thread(r, "mcp-sse-keepalive");
			t.setDaemon(true);
			return t;
		});
		this.heartbeatExecutor.scheduleAtFixedRate(this::sendHeartbeats, 25, 25, TimeUnit.SECONDS);
	}

	public RegisteredSession open(String endpointBase, UUID ownerSubject) {
		return open(endpointBase, null, ownerSubject);
	}

	public RegisteredSession open(String endpointBase, UUID ownerTenantId, UUID ownerSubject) {
		if (sessions.size() >= maxSessions) {
			throw BusinessException.serviceUnavailable("Too many active MCP SSE sessions");
		}
		String ownerKey = ownerKey(ownerTenantId, ownerSubject);
		long ownerActive = sessions.values().stream()
				.filter(e -> ownerKey.equals(e.ownerKey))
				.count();
		if (ownerActive >= maxSessionsPerOwner) {
			throw BusinessException.tooManyRequests("Too many active MCP SSE sessions for caller");
		}
		String sessionId = UUID.randomUUID().toString();
		SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
		SessionEntry entry = new SessionEntry(sessionId, ownerTenantId, ownerSubject, ownerKey, emitter);
		sessions.put(sessionId, entry);
		emitter.onCompletion(() -> sessions.remove(sessionId, entry));
		emitter.onTimeout(() -> {
			sessions.remove(sessionId, entry);
			emitter.complete();
		});
		emitter.onError(ex -> sessions.remove(sessionId, entry));

		if (endpointBase != null) {
			try {
				emitter.send(SseEmitter.event()
						.name("endpoint")
						.data(endpointBase + "?sessionId=" + sessionId));
			}
			catch (IOException ex) {
				sessions.remove(sessionId, entry);
				emitter.completeWithError(ex);
			}
		}
		return new RegisteredSession(sessionId, emitter);
	}

	public boolean exists(String sessionId, UUID callerTenantId, UUID callerSubject) {
		SessionEntry entry = sessions.get(sessionId);
		if (entry == null) {
			return false;
		}
		return matchesOwner(entry, callerTenantId, callerSubject);
	}

	public boolean sendMessage(String sessionId, UUID callerTenantId, UUID callerSubject,
			Object payload, ObjectMapper mapper) {
		SessionEntry entry = sessions.get(sessionId);
		if (entry == null || !matchesOwner(entry, callerTenantId, callerSubject)) {
			return false;
		}
		try {
			String json = mapper.writeValueAsString(payload);
			synchronized (entry) {
				entry.emitter.send(SseEmitter.event().name("message").data(json));
			}
			return true;
		}
		catch (IOException | IllegalStateException ex) {
			sessions.remove(sessionId, entry);
			return false;
		}
	}

	private static boolean matchesOwner(SessionEntry entry, UUID callerTenantId, UUID callerSubject) {
		return Objects.equals(entry.ownerTenantId, callerTenantId)
				&& Objects.equals(entry.ownerSubject, callerSubject);
	}

	private static String ownerKey(UUID tenantId, UUID subject) {
		return (tenantId != null ? tenantId : "_") + ":" + (subject != null ? subject : "_");
	}

	public int activeCount() {
		return sessions.size();
	}

	private void sendHeartbeats() {
		for (Map.Entry<String, SessionEntry> it : sessions.entrySet()) {
			SessionEntry entry = it.getValue();
			try {
				synchronized (entry) {
					entry.emitter.send(SseEmitter.event().comment("keepalive"));
				}
			}
			catch (IOException | IllegalStateException ex) {
				sessions.remove(it.getKey(), entry);
				log.debug("Cleaned dead MCP SSE session={}", it.getKey());
			}
		}
	}

	@PreDestroy
	public void shutdown() {
		heartbeatExecutor.shutdownNow();
		for (SessionEntry entry : sessions.values()) {
			try {
				entry.emitter.complete();
			}
			catch (RuntimeException ignored) {
				// ignore
			}
		}
		sessions.clear();
	}

	public record RegisteredSession(String sessionId, SseEmitter emitter) {
	}

	private record SessionEntry(
			String sessionId,
			UUID ownerTenantId,
			UUID ownerSubject,
			String ownerKey,
			SseEmitter emitter) {
	}
}
