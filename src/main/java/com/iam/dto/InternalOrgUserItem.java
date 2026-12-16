package com.iam.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** 内部接口按部门查询成员时返回 IAM userId 与邮箱。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class InternalOrgUserItem {

	private UUID id;

	/** 无邮箱时也要显式输出 {@code "email": null}。 */
	@JsonInclude(JsonInclude.Include.ALWAYS)
	private String email;

	public static InternalOrgUserItem of(UUID id, String email) {
		return new InternalOrgUserItem(id, email);
	}
}
