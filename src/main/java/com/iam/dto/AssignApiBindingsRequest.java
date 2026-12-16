package com.iam.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class AssignApiBindingsRequest {
	/** 要绑定到该 MENU/BUTTON 的 API 权限码列表（全量替换）。 */
	private List<String> apiPermissionCodes = new ArrayList<>();
}
