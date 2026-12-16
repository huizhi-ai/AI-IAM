package com.iam.dto;

import lombok.Data;

import java.util.UUID;

@Data
public class DelegatedRoleItem {

	private UUID id;
	private String code;
	private String name;
	private String dataScope;
	private boolean assignable;
	private String unassignableReason;
}
