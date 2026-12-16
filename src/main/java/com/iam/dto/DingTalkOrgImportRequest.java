package com.iam.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.ToString;

import java.util.List;
import java.util.UUID;

/** 管理台「钉钉导入组织架构」右侧预览确认导入。 */
@Data
public class DingTalkOrgImportRequest {

	public static final String MODE_CREATE = "CREATE";
	public static final String MODE_LINK = "LINK";

	@NotNull(message = "tenantId is required")
	private UUID tenantId;

	/** 新建用户的初始密码（IAM 里没有的人才会用到）；不发邮件，由管理员线下告知。绝不写日志。 */
	@ToString.Exclude
	private String initialPassword;

	@NotEmpty(message = "units is required")
	@Valid
	private List<Unit> units;

	@Data
	public static class Unit {

		/**
		 * 钉钉部门 id。预览里手新加的部门（manual=true）用负数临时编号，只用来表达这次请求里的上下级，不写入正式表。
		 */
		@NotNull(message = "dingDeptId is required")
		private Long dingDeptId;
		/** true = 预览里新加的 IAM 部门，不对应钉钉部门，也不受导入保护。 */
		private Boolean manual;
		/** CREATE = 新建 IAM 部门（默认）；LINK = 并入已有 IAM 部门 targetOrgUnitId。 */
		private String mode;
		/** CREATE 时的 IAM 部门名（可改名，默认钉钉名）。 */
		private String name;
		/** CREATE 时挂在哪个已有 IAM 部门下；与 parentDingDeptId 都为空 = 顶级。 */
		private UUID parentOrgUnitId;
		/** CREATE 时挂在本次一起导入的另一个钉钉部门（新建后的 IAM 部门）下。 */
		private Long parentDingDeptId;
		/** LINK 时的目标 IAM 部门。 */
		private UUID targetOrgUnitId;
		/** 要导入的钉钉员工 userid；部门里其余的人记为「未导入」，以后不会被提示为新成员。 */
		private List<String> dingUserids;
	}
}
