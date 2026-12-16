package com.iam.controller;

import com.iam.client.DingTalkClient;
import com.iam.client.dingtalk.DingTalkMobileLookup;
import com.iam.common.ApiResponse;
import com.iam.dto.DingTalkLookupResponse;
import com.iam.security.RequirePlatformAdmin;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 管理台钉钉辅助接口：按手机号查 unionId，便于「开通用户」时直接绑定。仅平台管理员可调。 */
@RestController
@RequestMapping("/api/v1/dingtalk")
@RequirePlatformAdmin
@RequiredArgsConstructor
public class DingTalkAdminController {

	private final DingTalkClient dingTalkClient;

	@GetMapping("/lookup-by-mobile")
	public ApiResponse<DingTalkLookupResponse> lookupByMobile(@RequestParam String mobile) {
		DingTalkMobileLookup lookup = dingTalkClient.resolveByMobile(mobile);
		DingTalkLookupResponse response = new DingTalkLookupResponse();
		response.setUnionId(lookup.unionId());
		response.setName(lookup.name());
		response.setEmail(lookup.email());
		response.setMobile(lookup.mobile());
		return ApiResponse.ok(response);
	}
}
