package com.iam.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 编辑权限码：只改展示信息。字段为 null 表示不修改。
 * {@code code} 创建后不可修改；传入且与原值不同会被拒绝（传相同值兼容前端整表单提交）。
 * {@code appCode} 传空字符串可清空为平台/全局。
 */
@Data
public class PermissionUpdateRequest {
	private String code;
	@Size(max = 256, message = "name 最长 256 个字符")
	private String name;
	private String kind;
	private String appCode;
	@Size(max = 512, message = "description 最长 512 个字符")
	private String description;
	/** 仅 kind=SCOPE 时有效；传空字符串可清空为非网关 SCOPE。 */
	private String gatewayAudience;
	private Boolean autoGrantOnAppAccess;
	private Boolean privilegedMachineOnly;
	private String riskLevel;
}
