package com.iam.service;

import com.iam.domain.Role;
import org.springframework.util.StringUtils;

import java.util.Comparator;
import java.util.List;

/** 数据范围档位与合并规则，从窄到宽排列；多角色取最宽。 */
public final class DataScopes {

	public static final String SELF = "SELF";
	public static final String SUBORDINATES = "SUBORDINATES";
	public static final String DEPT = "DEPT";
	public static final String DEPT_AND_CHILDREN = "DEPT_AND_CHILDREN";
	public static final String TENANT = "TENANT";

	public static final List<String> ORDER = List.of(SELF, SUBORDINATES, DEPT, DEPT_AND_CHILDREN, TENANT);

	private DataScopes() {
	}

	public static String widest(List<Role> roles) {
		if (roles == null || roles.isEmpty()) {
			return SELF;
		}
		return roles.stream()
				.map(Role::getDataScope)
				.filter(s -> StringUtils.hasText(s) && ORDER.contains(s))
				.max(Comparator.comparingInt(ORDER::indexOf))
				.orElse(SELF);
	}

	/** 待授予范围不能比操作人自身更宽。未知范围视为不可授予。 */
	public static boolean isNotWiderThan(String candidate, String operatorScope) {
		int left = ORDER.indexOf(candidate);
		int right = ORDER.indexOf(operatorScope);
		return left >= 0 && right >= 0 && left <= right;
	}

	/** 目标范围是否与基准相同或更宽。未知范围视为否。 */
	public static boolean isAtLeastAsWide(String candidate, String baseline) {
		if (candidate == null || baseline == null) {
			return false;
		}
		int left = ORDER.indexOf(candidate);
		int right = ORDER.indexOf(baseline);
		return left >= 0 && right >= 0 && left >= right;
	}

}
