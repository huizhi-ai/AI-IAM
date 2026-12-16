package com.iam.dto;

import lombok.Data;

@Data
public class UserUpdateRequest {
	private String username;
	private String displayName;
	private String email;
	private String phone;
}
