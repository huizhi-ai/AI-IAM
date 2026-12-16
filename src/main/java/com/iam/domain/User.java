package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class User {

	private UUID id;
	private String username;
	private String displayName;
	private String email;
	private String phone;
	private String status;
	/** HUMAN（默认）或 SYSTEM，见 {@link UserTypes}。 */
	private String userType;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
