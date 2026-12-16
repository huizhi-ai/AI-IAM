package com.iam.config;

import com.iam.client.fxiaoke.FxiaokeConstants;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Data
@ConfigurationProperties(prefix = "iam.fxiaoke")
public class FxiaokeProperties {

	private boolean enabled = false;
	private String baseUrl = "https://open.fxiaoke.com";
	private String appId = "";
	private String appSecret = "";
	private String permanentCode = "";
	/** Public web origin for OAuth redirect, e.g. https://iam.example.com */
	private String publicBaseUrl = "";
	/** Frontend callback path appended to public base URL */
	private String redirectPath = "/sso/fxiaoke";
	/** Tenant code for auto-provisioned SSO users */
	private String defaultTenantCode = "";
	private boolean autoProvision = true;
	/**
	 * 首登时按纷享员工邮箱（忽略大小写）把纷享身份绑定到已存在的 ACTIVE IAM 用户，而不是新建用户。
	 * 这是"绑定"而不是"开通"：开启后即使 autoProvision=false 也会绑定已有用户（只是不会新建）。
	 */
	private boolean linkExistingByEmail = false;
	/**
	 * 首登默认角色，逗号分隔。不带冒号 = 租户级角色；{@code appCode:roleCode}（如 {@code demo:member}）= 应用角色。
	 */
	private List<String> defaultRoleCodes = new ArrayList<>();
	/** 首次 SSO 必须开通的应用，避免带着未授权的 app 登录 403。 */
	private List<String> defaultAppCodes = new ArrayList<>();

	public boolean isSsoConfigured() {
		return enabled
				&& StringUtils.hasText(appId)
				&& StringUtils.hasText(appSecret);
	}

	public boolean isEmployeeQueryConfigured() {
		return isSsoConfigured() && StringUtils.hasText(permanentCode);
	}

	public String normalizedBaseUrl() {
		String base = baseUrl == null ? "" : baseUrl.trim();
		while (base.endsWith("/")) {
			base = base.substring(0, base.length() - 1);
		}
		return base;
	}

	public String corpAccessTokenUrl() {
		return normalizedBaseUrl() + FxiaokeConstants.CORP_ACCESS_TOKEN_PATH;
	}

	public String getUserInfoByCodeUrl() {
		return normalizedBaseUrl() + FxiaokeConstants.GET_USER_INFO_BY_CODE_PATH;
	}

	public String crmQueryUrl() {
		return normalizedBaseUrl() + FxiaokeConstants.CRM_DATA_QUERY_PATH;
	}

	public List<String> resolveDefaultRoleCodes() {
		Set<String> codes = new LinkedHashSet<>();
		for (String raw : defaultRoleCodes) {
			if (!StringUtils.hasText(raw)) {
				continue;
			}
			Arrays.stream(raw.split("[,;\\s]+"))
					.map(String::trim)
					.filter(StringUtils::hasText)
					.map(code -> code.toLowerCase(Locale.ROOT))
					.forEach(codes::add);
		}
		return List.copyOf(codes);
	}

	public List<String> resolveDefaultAppCodes() {
		Set<String> codes = new LinkedHashSet<>();
		for (String raw : defaultAppCodes) {
			if (!StringUtils.hasText(raw)) {
				continue;
			}
			Arrays.stream(raw.split("[,;\\s]+"))
					.map(String::trim)
					.filter(StringUtils::hasText)
					.map(code -> code.toLowerCase(Locale.ROOT))
					.forEach(codes::add);
		}
		return List.copyOf(codes);
	}
}
