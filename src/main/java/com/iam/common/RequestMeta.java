package com.iam.common;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;

/** 审计用的客户端 IP / UA；无 HTTP 上下文时返回 null。 */
public final class RequestMeta {

	/** 与 audit_events.ip_address、admin_audit_logs.ip 的 VARCHAR(64) 一致；X-Forwarded-For 由客户端控制，必须截断。 */
	public static final int MAX_IP_LENGTH = 64;

	private RequestMeta() {
	}

	public static String ip() {
		HttpServletRequest request = current();
		if (request == null) {
			return null;
		}
		String forwarded = request.getHeader("X-Forwarded-For");
		if (forwarded != null && !forwarded.isBlank()) {
			return truncate(forwarded.split(",")[0].trim(), MAX_IP_LENGTH);
		}
		return truncate(request.getRemoteAddr(), MAX_IP_LENGTH);
	}

	public static String userAgent() {
		HttpServletRequest request = current();
		if (request == null) {
			return null;
		}
		String ua = request.getHeader("User-Agent");
		if (ua == null) {
			return null;
		}
		return truncate(ua, 512);
	}

	/**
	 * 安全限流/锁定用的客户端 IP：仅当 {@code remoteAddr} 命中 {@code trustedProxyCidrs} 时，
	 * 才从右向左解析 {@code X-Forwarded-For}，返回最右侧非可信代理的真实客户端跳；否则一律使用 {@code remoteAddr}，
	 * 防止客户端伪造 {@code X-Forwarded-For} 首段绕过限流或恶意封锁出口 IP。
	 */
	public static String trustedClientIp(String trustedProxyCidrs) {
		HttpServletRequest request = current();
		if (request == null) {
			return null;
		}
		String remoteAddr = normalizeIpToken(request.getRemoteAddr());
		List<CidrBlock> trusted = parseCidrs(trustedProxyCidrs);
		if (remoteAddr == null || trusted.isEmpty() || !matchesAny(remoteAddr, trusted)) {
			return truncate(remoteAddr, MAX_IP_LENGTH);
		}
		String forwarded = request.getHeader("X-Forwarded-For");
		if (forwarded != null && !forwarded.isBlank()) {
			String[] hops = forwarded.split(",");
			String rightmostValid = null;
			for (int i = hops.length - 1; i >= 0; i--) {
				String candidate = normalizeIpToken(hops[i]);
				if (candidate == null) {
					continue;
				}
				if (rightmostValid == null) {
					rightmostValid = candidate;
				}
				if (!matchesAny(candidate, trusted)) {
					return truncate(candidate, MAX_IP_LENGTH);
				}
			}
			if (rightmostValid != null) {
				return truncate(rightmostValid, MAX_IP_LENGTH);
			}
		}
		return truncate(remoteAddr, MAX_IP_LENGTH);
	}

	private static String normalizeIpToken(String raw) {
		if (raw == null) {
			return null;
		}
		String trimmed = raw.trim();
		if (trimmed.isEmpty()) {
			return null;
		}
		// 去掉 IPv6 方括号或 IPv4:port 端口后缀
		if (trimmed.startsWith("[") && trimmed.contains("]")) {
			trimmed = trimmed.substring(1, trimmed.indexOf(']'));
		}
		else if (trimmed.indexOf('.') >= 0 && trimmed.indexOf(':') > 0) {
			trimmed = trimmed.substring(0, trimmed.indexOf(':'));
		}
		return trimmed;
	}

	private static List<CidrBlock> parseCidrs(String raw) {
		if (raw == null || raw.isBlank()) {
			return List.of();
		}
		List<CidrBlock> list = new ArrayList<>();
		for (String part : raw.split("[,;\\s]+")) {
			CidrBlock block = CidrBlock.parse(part.trim());
			if (block != null) {
				list.add(block);
			}
		}
		return list;
	}

	private static boolean matchesAny(String ip, List<CidrBlock> blocks) {
		InetAddress addr = parseIp(ip);
		if (addr == null) {
			return false;
		}
		for (CidrBlock block : blocks) {
			if (block.matches(addr)) {
				return true;
			}
		}
		return false;
	}

	private static InetAddress parseIp(String literal) {
		if (literal == null || literal.isBlank()) {
			return null;
		}
		// 仅解析字面 IP 地址，避免触发 DNS 查询
		try {
			byte[] parsed = parseNumericAddress(literal);
			return parsed != null ? InetAddress.getByAddress(parsed) : null;
		}
		catch (UnknownHostException ex) {
			return null;
		}
	}

	private static byte[] parseNumericAddress(String literal) {
		if (literal.indexOf(':') < 0 && !literal.chars().allMatch(c -> (c >= '0' && c <= '9') || c == '.')) {
			return null;
		}
		if (literal.indexOf(':') >= 0 && !literal.chars().allMatch(c ->
				(c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F') || c == ':' || c == '.')) {
			return null;
		}
		try {
			return InetAddress.getByName(literal).getAddress();
		}
		catch (UnknownHostException ex) {
			return null;
		}
	}

	private record CidrBlock(byte[] network, int prefixBits) {
		static CidrBlock parse(String raw) {
			if (raw == null || raw.isBlank()) {
				return null;
			}
			int slash = raw.indexOf('/');
			String addrPart = slash >= 0 ? raw.substring(0, slash).trim() : raw.trim();
			InetAddress addr = parseIp(addrPart);
			if (addr == null) {
				return null;
			}
			byte[] bytes = addr.getAddress();
			int maxBits = bytes.length * 8;
			int prefix = maxBits;
			if (slash >= 0) {
				try {
					prefix = Integer.parseInt(raw.substring(slash + 1).trim());
				}
				catch (NumberFormatException ex) {
					return null;
				}
				if (prefix < 0 || prefix > maxBits) {
					return null;
				}
			}
			return new CidrBlock(bytes, prefix);
		}

		boolean matches(InetAddress candidate) {
			byte[] target = candidate.getAddress();
			if (target.length != network.length) {
				return false;
			}
			int fullBytes = prefixBits / 8;
			for (int i = 0; i < fullBytes; i++) {
				if (target[i] != network[i]) {
					return false;
				}
			}
			int remBits = prefixBits % 8;
			if (remBits == 0) {
				return true;
			}
			int mask = (0xFF << (8 - remBits)) & 0xFF;
			return (target[fullBytes] & mask) == (network[fullBytes] & mask);
		}
	}

	private static String truncate(String value, int max) {
		return value == null || value.length() <= max ? value : value.substring(0, max);
	}

	private static HttpServletRequest current() {
		var attributes = RequestContextHolder.getRequestAttributes();
		if (attributes instanceof ServletRequestAttributes servletAttributes) {
			return servletAttributes.getRequest();
		}
		return null;
	}
}
