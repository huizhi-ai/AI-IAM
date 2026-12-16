package com.iam.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 整体替换角色直接绑定的权限码。允许传空数组 = 清空直接绑定
 * （否则角色的最后一个直接权限码永远去不掉，删除权限码时「先解除引用」就走不通）。
 */
@Data
public class AssignPermissionsRequest {
	@NotNull(message = "permissionCodes is required")
	private List<String> permissionCodes;
}
