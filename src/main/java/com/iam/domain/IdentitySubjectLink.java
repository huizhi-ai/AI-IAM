package com.iam.domain;

import lombok.Data;

import java.util.UUID;

/** federated_identities 的 subject → IAM 用户（批量匹配用）。 */
@Data
public class IdentitySubjectLink {

	private String subject;
	private UUID userId;
}
