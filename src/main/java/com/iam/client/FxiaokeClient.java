package com.iam.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iam.client.fxiaoke.FxiaokeConstants;
import com.iam.client.fxiaoke.FxiaokeCorpAccessTokenRequest;
import com.iam.client.fxiaoke.FxiaokeCorpAccessTokenResponse;
import com.iam.client.fxiaoke.FxiaokeCrmQueryRequest;
import com.iam.client.fxiaoke.FxiaokeCrmQueryResponse;
import com.iam.client.fxiaoke.FxiaokeEmployee;
import com.iam.client.fxiaoke.FxiaokeUserInfoByCodeRequest;
import com.iam.client.fxiaoke.FxiaokeUserInfoByCodeResponse;
import com.iam.common.BusinessException;
import com.iam.config.FxiaokeProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class FxiaokeClient {

	private final RestClient httpRestClient;
	private final FxiaokeProperties properties;
	private final HttpRetryExecutor httpRetryExecutor;
	private final ObjectMapper objectMapper;

	public String resolveOpenUserIdByCode(String code) {
		if (!StringUtils.hasText(code)) {
			throw ssoFailed("缺少授权码 code");
		}
		FxiaokeUserInfoByCodeRequest body = new FxiaokeUserInfoByCodeRequest(
				properties.getAppId(),
				properties.getAppSecret(),
				code.trim());
		String url = properties.getUserInfoByCodeUrl() + "?thirdTraceId=" + UUID.randomUUID();
		FxiaokeUserInfoByCodeResponse response = httpRetryExecutor.execute("fxiaoke-user-by-code",
				() -> httpRestClient.post()
						.uri(url)
						.contentType(MediaType.APPLICATION_JSON)
						.accept(MediaType.APPLICATION_JSON)
						.body(body)
						.retrieve()
						.body(FxiaokeUserInfoByCodeResponse.class));
		if (response == null) {
			throw ssoFailed("纷享销客免登响应为空");
		}
		if (response.getErrorCode() != null && response.getErrorCode() != 0) {
			throw ssoFailed("纷享销客免登失败：" + response.getErrorCode()
					+ (StringUtils.hasText(response.getErrorMessage()) ? " " + response.getErrorMessage() : ""));
		}
		String openUserId = response.getData();
		if (!StringUtils.hasText(openUserId)) {
			throw ssoFailed("纷享销客免登响应缺少 openUserId");
		}
		return openUserId.trim();
	}

	public FxiaokeEmployee queryEmployeeByOpenUserId(String openUserId) {
		if (!properties.isEmployeeQueryConfigured()) {
			throw ssoFailed("纷享销客员工查询未配置 permanentCode");
		}
		if (!StringUtils.hasText(openUserId)) {
			throw ssoFailed("缺少 openUserId");
		}
		FxiaokeCorpAccessTokenResponse token = fetchCorpAccessToken();
		return queryEmployeeByOpenUserId(token.getCorpAccessToken(), token.getCorpId(), openUserId);
	}

	public FxiaokeEmployee queryEmployeeByOpenUserId(String corpAccessToken, String corpId, String openUserId) {
		String trimmed = openUserId.trim();
		FxiaokeCrmQueryResponse response = postEmployeeQuery(
				buildEmployeeByOpenUserIdRequest(corpAccessToken, corpId, trimmed));
		if (response == null || (response.getErrorCode() != null && response.getErrorCode() != 0)) {
			throw ssoFailed("纷享销客查询员工失败："
					+ (response == null ? "empty response" : response.getErrorCode() + " " + response.getErrorMessage()));
		}
		List<JsonNode> list = extractDataList(response.getData());
		if (list.isEmpty()) {
			throw ssoFailed("纷享销客未找到 openUserId 对应的员工信息");
		}
		JsonNode row = list.get(0);
		String name = employeeDisplayName(row);
		return new FxiaokeEmployee(trimmed, name, text(row, "email"), text(row, "phone"));
	}

	private FxiaokeCorpAccessTokenResponse fetchCorpAccessToken() {
		FxiaokeCorpAccessTokenRequest body = new FxiaokeCorpAccessTokenRequest(
				properties.getAppId(),
				properties.getAppSecret(),
				properties.getPermanentCode(),
				"app_secret");
		String url = properties.corpAccessTokenUrl() + "?thirdTraceId=" + UUID.randomUUID();
		FxiaokeCorpAccessTokenResponse response = httpRetryExecutor.execute("fxiaoke-corp-token",
				() -> httpRestClient.post()
						.uri(url)
						.contentType(MediaType.APPLICATION_JSON)
						.accept(MediaType.APPLICATION_JSON)
						.body(body)
						.retrieve()
						.body(FxiaokeCorpAccessTokenResponse.class));
		assertSuccess(response == null ? null : response.getErrorCode(),
				response == null ? "empty response" : response.getErrorMessage());
		if (response == null || !response.hasRequiredFields()) {
			throw ssoFailed("纷享销客授权响应缺少 corpAccessToken 或 corpId");
		}
		return response;
	}

	private FxiaokeCrmQueryRequest buildEmployeeByOpenUserIdRequest(
			String corpAccessToken, String corpId, String openUserId) {
		return FxiaokeCrmQueryRequest.builder()
				.corpAccessToken(corpAccessToken)
				.corpId(corpId)
				.currentOpenUserId(openUserId)
				.data(FxiaokeCrmQueryRequest.QueryData.builder()
						.dataObjectApiName(FxiaokeConstants.DATA_OBJECT_PERSONNEL)
						.search_query_info(FxiaokeCrmQueryRequest.SearchQueryInfo.builder()
								.offset(0)
								.limit(1)
								.filters(List.of(FxiaokeCrmQueryRequest.Filter.builder()
										.field_name(FxiaokeConstants.FIELD_PERSONNEL_USER_ID)
										.field_values(List.of(openUserId))
										.operator(FxiaokeConstants.OPERATOR_EQ)
										.build()))
								.orders(List.of())
								.build())
						.build())
				.build();
	}

	private FxiaokeCrmQueryResponse postEmployeeQuery(FxiaokeCrmQueryRequest request) {
		String url = properties.crmQueryUrl() + "?thirdTraceId=" + UUID.randomUUID();
		return httpRetryExecutor.execute("fxiaoke-employee-by-open-user-id",
				() -> httpRestClient.post()
						.uri(url)
						.contentType(MediaType.APPLICATION_JSON)
						.accept(MediaType.APPLICATION_JSON)
						.body(request)
						.retrieve()
						.body(FxiaokeCrmQueryResponse.class));
	}

	private List<JsonNode> extractDataList(JsonNode data) {
		if (data == null || data.isNull()) {
			return List.of();
		}
		if (data.isArray()) {
			return objectMapper.convertValue(data,
					objectMapper.getTypeFactory().constructCollectionType(List.class, JsonNode.class));
		}
		JsonNode list = data.get("dataList");
		if (list != null && list.isArray()) {
			return objectMapper.convertValue(list,
					objectMapper.getTypeFactory().constructCollectionType(List.class, JsonNode.class));
		}
		if (data.has(FxiaokeConstants.FIELD_PERSONNEL_USER_ID) || data.has("name")) {
			return List.of(data);
		}
		return List.of();
	}

	private static String employeeDisplayName(JsonNode row) {
		String name = text(row, "name");
		if (!StringUtils.hasText(name)) {
			name = text(row, "full_name");
		}
		return name;
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node == null ? null : node.get(field);
		return value == null || value.isNull() ? null : value.asText(null);
	}

	private static void assertSuccess(Integer errorCode, String errorMessage) {
		if (errorCode == null || errorCode == 0) {
			return;
		}
		throw ssoFailed("纷享销客接口错误：" + errorCode
				+ (StringUtils.hasText(errorMessage) ? " " + errorMessage : ""));
	}

	private static BusinessException ssoFailed(String message) {
		return BusinessException.ssoFailed(message);
	}
}
