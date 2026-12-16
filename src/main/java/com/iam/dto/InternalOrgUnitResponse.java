package com.iam.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 内部接口返回的部门树节点；不含成员数。 */
@Data
public class InternalOrgUnitResponse {

	private UUID id;
	private UUID parentId;
	private String code;
	private String name;
	private Integer sortOrder;
	private String status;
	private List<InternalOrgUnitResponse> children = new ArrayList<>();
}
