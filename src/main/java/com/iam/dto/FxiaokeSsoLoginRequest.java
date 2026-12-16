package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.UUID;

@Data
public class FxiaokeSsoLoginRequest {

	@NotBlank(message = "code is required")
	@Size(max = 512)
	private String code;
	/** 必须与 authorize-url 返回的 state 一致，服务端一次性消费。 */
	@NotBlank(message = "state is required")
	@Size(max = 128)
	private String state;
	private UUID tenantId;
	private String app;
}
