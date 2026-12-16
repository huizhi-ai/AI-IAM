package com.iam.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

/** 当前用户跨租户可访问的应用清单，供「切换上下文」使用。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MyAccessResponse {
	private UUID tenantId;
	private String tenantCode;
	private String tenantName;
	private List<AppResponse> apps;
}
