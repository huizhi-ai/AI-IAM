package com.iam.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class AssignPermissionGroupsRequest {
	@NotNull(message = "groupCodes is required")
	private List<String> groupCodes = new ArrayList<>();
}
