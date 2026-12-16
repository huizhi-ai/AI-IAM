package com.iam.service;

import com.iam.config.IamProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 应用首次开通时的默认应用角色（{@code iam.app-default-roles.<app>}）。
 * 只回答「给哪些 code」，由各开通入口（管理台、委托加人、纷享首登）按自己的校验与审计去授予，且只在第一次开通时调用。
 */
@Component
@RequiredArgsConstructor
public class AppDefaultRoles {

	/** 应用入场券角色：开通应用时总是保留。 */
	public static final String ENTRY_ROLE = "user";

	private final IamProperties iamProperties;

	public boolean isConfigured(String appCode) {
		return !iamProperties.resolveAppDefaultRoles(appCode).isEmpty();
	}

	/** 配置的默认角色（不含入场券 user）；未配置返回空列表。 */
	public List<String> configured(String appCode) {
		return iamProperties.resolveAppDefaultRoles(appCode).stream()
				.filter(code -> !ENTRY_ROLE.equals(code))
				.toList();
	}

	/** 首次开通要授予的全部角色：入场券 user + 配置的默认角色；未配置返回空列表（调用方走原逻辑）。 */
	public List<String> forNewAssignment(String appCode) {
		List<String> configured = configured(appCode);
		if (!isConfigured(appCode)) {
			return List.of();
		}
		List<String> codes = new ArrayList<>();
		codes.add(ENTRY_ROLE);
		codes.addAll(configured);
		return List.copyOf(codes);
	}
}
