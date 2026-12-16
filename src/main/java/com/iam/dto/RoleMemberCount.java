package com.iam.dto;

import lombok.Data;

import java.util.UUID;

@Data
public class RoleMemberCount {
	private UUID roleId;
	private Long memberCount;
}
