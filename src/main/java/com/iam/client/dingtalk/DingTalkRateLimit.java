package com.iam.client.dingtalk;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 识别钉钉旧版服务端 API（oapi / topapi）HTTP 200 返回体里的限流错误码。
 * <p>
 * 参考钉钉文档「调用频率限制」：
 * <ul>
 *   <li>90002：全局维度，所有企业所有应用调用同一接口超限（文档建议等待 1 秒再试、错峰避开整点）；</li>
 *   <li>90018：本应用调用单个接口超过 40 次/秒；</li>
 *   <li>90006：本应用调用单个接口超过 1500 次/分；</li>
 *   <li>90005：本企业调用单个接口超过 1500 次/分。</li>
 * </ul>
 * topapi 常把它们包在 {@code errcode=88} 里，具体码放在 {@code sub_code} 字段，或只写在 errmsg 里，例如
 * {@code ding talk error[subcode=90002,submsg=...建议错开整点时刻调用该接口...]}（2026-11-19 实测）。
 */
public final class DingTalkRateLimit {

	/** topapi 的通用错误码，真实原因见 sub_code。 */
	public static final int WRAPPER_ERRCODE = 88;
	public static final Set<Integer> RATE_LIMIT_CODES = Set.of(90002, 90005, 90006, 90018);
	/** errmsg 里的「限制将在 2026-11-19 20:30:01 结束」，钉钉按北京时间给出。 */
	private static final Pattern LIMIT_ENDS_AT = Pattern.compile("限制将在\\s*(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2})\\s*结束");
	private static final DateTimeFormatter LIMIT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
	private static final ZoneId DINGTALK_ZONE = ZoneId.of("Asia/Shanghai");
	/** 按「结束时间」等待的上限，防止钉钉给出异常的时间导致长时间阻塞。 */
	static final long MAX_WAIT_UNTIL_END_MS = 30_000L;
	private static final Pattern SUBCODE_IN_MSG = Pattern.compile("sub_?code\\s*[=:]\\s*\"?(\\d+)");

	private DingTalkRateLimit() {
	}

	public static boolean isRateLimited(JsonNode response) {
		if (response == null) {
			return false;
		}
		int errcode = response.path("errcode").asInt(0);
		if (RATE_LIMIT_CODES.contains(errcode)) {
			return true;
		}
		if (errcode != WRAPPER_ERRCODE) {
			return false;
		}
		if (RATE_LIMIT_CODES.contains(parseCode(response.path("sub_code").asText("")))) {
			return true;
		}
		Matcher m = SUBCODE_IN_MSG.matcher(response.path("errmsg").asText(""));
		return m.find() && RATE_LIMIT_CODES.contains(parseCode(m.group(1)));
	}

	/** 从 errmsg 解析限流结束时间；解析不了返回 empty。 */
	public static Optional<Instant> limitEndsAt(JsonNode response) {
		if (response == null) {
			return Optional.empty();
		}
		Matcher m = LIMIT_ENDS_AT.matcher(response.path("errmsg").asText("") + " " + response.path("sub_msg").asText(""));
		if (!m.find()) {
			return Optional.empty();
		}
		try {
			return Optional.of(LocalDateTime.parse(m.group(1), LIMIT_TIME).atZone(DINGTALK_ZONE).toInstant());
		}
		catch (DateTimeParseException ex) {
			return Optional.empty();
		}
	}

	/**
	 * 本次重试前等多久：指数退避值，与「限制结束时间 + 200ms」取较大者（后者最多 30 秒）。
	 *
	 * @param backoffMs 本次的指数退避值（1s、2s、4s…）
	 */
	public static long waitMs(JsonNode response, long backoffMs, Instant now) {
		long untilEnd = limitEndsAt(response)
				.map(end -> Duration.between(now, end).toMillis() + 200L)
				.map(ms -> Math.min(ms, MAX_WAIT_UNTIL_END_MS))
				.orElse(0L);
		return Math.max(backoffMs, untilEnd);
	}

	/** 日志用的简短描述：errcode / sub_code / errmsg / sub_msg / request_id。 */
	public static String describe(JsonNode response) {
		if (response == null) {
			return "empty response";
		}
		StringBuilder sb = new StringBuilder("errcode=").append(response.path("errcode").asText(""));
		appendIfPresent(sb, response, "sub_code");
		appendIfPresent(sb, response, "errmsg");
		appendIfPresent(sb, response, "sub_msg");
		appendIfPresent(sb, response, "request_id");
		return sb.toString();
	}

	private static void appendIfPresent(StringBuilder sb, JsonNode response, String field) {
		JsonNode value = response.get(field);
		if (value != null && !value.isNull() && !value.asText("").isEmpty()) {
			sb.append(' ').append(field).append('=').append(value.asText());
		}
	}

	private static int parseCode(String text) {
		try {
			return Integer.parseInt(text.trim());
		}
		catch (NumberFormatException ex) {
			return -1;
		}
	}
}
