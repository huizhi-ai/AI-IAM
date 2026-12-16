package com.iam.common;

import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

/**
 * 带分页总数的响应：在 {@link ApiResponse} 的 code / message / data 之外多一个 {@code total}
 * （满足筛选条件的总条数，与 limit / offset 无关）。data 形状不变，旧前端可忽略 total。
 */
@Getter
@Setter
@ToString(callSuper = true)
@EqualsAndHashCode(callSuper = true)
public class PagedApiResponse<T> extends ApiResponse<T> {

	private long total;

	public PagedApiResponse() {
	}

	public static <T> PagedApiResponse<T> ok(T data, long total) {
		PagedApiResponse<T> response = new PagedApiResponse<>();
		response.setCode(0);
		response.setMessage("success");
		response.setData(data);
		response.setTotal(total);
		return response;
	}
}
