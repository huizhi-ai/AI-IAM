package com.iam.controller;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.common.GlobalExceptionHandler;
import com.iam.dto.DelegatedRoleDetail;
import com.iam.dto.DelegatedRoleItem;
import com.iam.service.AppDelegatedAdminService;
import com.iam.service.AppDelegatedRoleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class InternalAppDelegatedAdminControllerRolesTest {

	private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID OPERATOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
	private static final UUID ROLE_ID = UUID.fromString("99999999-9999-9999-9999-999999999999");
	private static final String BASE = "/api/v1/internal/apps/notes/delegated";
	private static final String QS = "?tenantId=" + TENANT_ID + "&operatorUserId=" + OPERATOR_ID;

	@Mock private AppDelegatedAdminService adminService;
	@Mock private AppDelegatedRoleService roleService;

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.standaloneSetup(new InternalAppDelegatedAdminController(adminService, roleService))
				.setControllerAdvice(new GlobalExceptionHandler())
				.build();
	}

	@Test
	void getRoles_withoutView_keepsLegacyListing() throws Exception {
		DelegatedRoleItem item = new DelegatedRoleItem();
		item.setCode("user");
		when(adminService.listRoles(TENANT_ID, "notes", OPERATOR_ID)).thenReturn(List.of(item));

		mvc.perform(get(BASE + "/roles" + QS))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[0].code").value("user"));
		verify(roleService, never()).listManageableRoles(any(), any(), any());
	}

	@Test
	void getRoles_viewManage_routesToManageableListing() throws Exception {
		DelegatedRoleDetail detail = new DelegatedRoleDetail();
		detail.setCode("member");
		detail.setUneditableReason("BUILTIN_ROLE_LOCKED");
		when(roleService.listManageableRoles(TENANT_ID, "notes", OPERATOR_ID)).thenReturn(List.of(detail));

		mvc.perform(get(BASE + "/roles" + QS + "&view=manage"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[0].code").value("member"))
				.andExpect(jsonPath("$.data[0].uneditableReason").value("BUILTIN_ROLE_LOCKED"));
		verify(adminService, never()).listRoles(any(), any(), any());
	}

	@Test
	void roleCrud_routes_andRejectionCarriesReasonCode() throws Exception {
		DelegatedRoleDetail detail = new DelegatedRoleDetail();
		detail.setId(ROLE_ID);
		when(roleService.getRole(TENANT_ID, "notes", OPERATOR_ID, ROLE_ID)).thenReturn(detail);
		when(roleService.createRole(eq(TENANT_ID), eq("notes"), eq(OPERATOR_ID), any())).thenReturn(detail);
		when(roleService.updateRole(eq(TENANT_ID), eq("notes"), eq(OPERATOR_ID), eq(ROLE_ID), any()))
				.thenThrow(BusinessException.withReason(ErrorCodes.FORBIDDEN, "内置角色不能修改或删除", "BUILTIN_ROLE_LOCKED"));

		mvc.perform(get(BASE + "/roles/" + ROLE_ID + QS))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.id").value(ROLE_ID.toString()));
		mvc.perform(post(BASE + "/roles" + QS).contentType(MediaType.APPLICATION_JSON)
						.content("{\"name\":\"示例专员\",\"dataScope\":\"SELF\",\"permissionCodes\":[\"notes.notes.task.menu\"]}"))
				.andExpect(status().isOk());
		mvc.perform(put(BASE + "/roles/" + ROLE_ID + QS).contentType(MediaType.APPLICATION_JSON)
						.content("{\"name\":\"x\"}"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value(ErrorCodes.FORBIDDEN))
				.andExpect(jsonPath("$.data.reasonCode").value("BUILTIN_ROLE_LOCKED"));
		mvc.perform(delete(BASE + "/roles/" + ROLE_ID + QS))
				.andExpect(status().isOk());
		verify(roleService).deleteRole(TENANT_ID, "notes", OPERATOR_ID, ROLE_ID);
	}
}
