package com.iam.client.fxiaoke;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class FxiaokeCrmQueryRequest {

	private String corpAccessToken;
	private String corpId;
	private String currentOpenUserId;
	private QueryData data;

	@Data
	@Builder
	@NoArgsConstructor
	@AllArgsConstructor
	public static class QueryData {
		private String dataObjectApiName;
		private SearchQueryInfo search_query_info;
	}

	@Data
	@Builder
	@NoArgsConstructor
	@AllArgsConstructor
	public static class SearchQueryInfo {
		private int offset;
		private int limit;
		private List<Filter> filters;
		private List<Order> orders;
	}

	@Data
	@Builder
	@NoArgsConstructor
	@AllArgsConstructor
	public static class Filter {
		private String field_name;
		private List<String> field_values;
		private String operator;
	}

	@Data
	@Builder
	@NoArgsConstructor
	@AllArgsConstructor
	public static class Order {
		private String fieldName;
		private boolean isAsc;
	}
}
