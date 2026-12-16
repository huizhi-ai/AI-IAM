package com.iam.dto;

import lombok.AccessLevel;
import lombok.Data;
import lombok.Setter;

import java.util.Arrays;
import java.util.List;

/**
 * 单表动态查询：条件字段统一用 List + IN。
 * setter 支持单个 / 多个 varargs / List。
 */
@Data
public class DingTalkUserQuery {

	@Setter(AccessLevel.NONE)
	private List<String> dingUserids;
	@Setter(AccessLevel.NONE)
	private List<String> unionIds;
	@Setter(AccessLevel.NONE)
	private List<String> mobiles;
	@Setter(AccessLevel.NONE)
	private List<String> emails;
	@Setter(AccessLevel.NONE)
	private List<String> orgEmails;
	@Setter(AccessLevel.NONE)
	private List<String> jobNumbers;
	@Setter(AccessLevel.NONE)
	private List<String> names;
	@Setter(AccessLevel.NONE)
	private List<String> statuses;
	private String keyword;
	private Integer offset;
	private Integer limit;

	public void setDingUserids(List<String> dingUserids) {
		this.dingUserids = dingUserids;
	}

	public void setDingUserids(String... dingUserids) {
		this.dingUserids = asList(dingUserids);
	}

	public void setUnionIds(List<String> unionIds) {
		this.unionIds = unionIds;
	}

	public void setUnionIds(String... unionIds) {
		this.unionIds = asList(unionIds);
	}

	public void setMobiles(List<String> mobiles) {
		this.mobiles = mobiles;
	}

	public void setMobiles(String... mobiles) {
		this.mobiles = asList(mobiles);
	}

	public void setEmails(List<String> emails) {
		this.emails = emails;
	}

	public void setEmails(String... emails) {
		this.emails = asList(emails);
	}

	public void setOrgEmails(List<String> orgEmails) {
		this.orgEmails = orgEmails;
	}

	public void setOrgEmails(String... orgEmails) {
		this.orgEmails = asList(orgEmails);
	}

	public void setJobNumbers(List<String> jobNumbers) {
		this.jobNumbers = jobNumbers;
	}

	public void setJobNumbers(String... jobNumbers) {
		this.jobNumbers = asList(jobNumbers);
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
