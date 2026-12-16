package com.iam.dto;

import lombok.AccessLevel;
import lombok.Data;
import lombok.Setter;

import java.util.Arrays;
import java.util.List;

/**
 * 单表动态查询：条件字段统一用 List + IN。
 * setter 支持单个 / 多个 varargs / List，例如 setDingDeptIds(1L)、setDingDeptIds(1L, 2L)、setDingDeptIds(list)。
 */
@Data
public class DingTalkDepartmentQuery {

	@Setter(AccessLevel.NONE)
	private List<Long> dingDeptIds;
	@Setter(AccessLevel.NONE)
	private List<Long> parentDingDeptIds;
	@Setter(AccessLevel.NONE)
	private List<String> names;
	@Setter(AccessLevel.NONE)
	private List<String> statuses;
	private String keyword;
	private Integer offset;
	private Integer limit;

	public void setDingDeptIds(List<Long> dingDeptIds) {
		this.dingDeptIds = dingDeptIds;
	}

	public void setDingDeptIds(Long... dingDeptIds) {
		this.dingDeptIds = asList(dingDeptIds);
	}

	public void setParentDingDeptIds(List<Long> parentDingDeptIds) {
		this.parentDingDeptIds = parentDingDeptIds;
	}

	public void setParentDingDeptIds(Long... parentDingDeptIds) {
		this.parentDingDeptIds = asList(parentDingDeptIds);
	}

	public void setNames(List<String> names) {
		this.names = names;
	}

	public void setNames(String... names) {
		this.names = asList(names);
	}

	public void setStatuses(List<String> statuses) {
		this.statuses = statuses;
	}

	public void setStatuses(String... statuses) {
		this.statuses = asList(statuses);
	}

	@SafeVarargs
	private static <T> List<T> asList(T... values) {
		if (values == null) {
			return null;
		}
		return Arrays.asList(values);
	}
}
