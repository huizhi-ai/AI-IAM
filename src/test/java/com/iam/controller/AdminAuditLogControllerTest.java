package com.iam.controller;

import com.iam.common.PagedApiResponse;
import com.iam.dto.AdminAuditLogResponse;
import com.iam.service.AdminAuditService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminAuditLogControllerTest {

	@Mock
	private AdminAuditService adminAuditService;

	@InjectMocks
	private AdminAuditLogController controller;

	@Test
	void list_returnsPageAsData_andFilteredTotal() {
		List<AdminAuditLogResponse> page = List.of(new AdminAuditLogResponse(), new AdminAuditLogResponse());
		when(adminAuditService.list("roles", "delete", null, 2, 4)).thenReturn(page);
		when(adminAuditService.count("roles", "delete", null)).thenReturn(9L);

		PagedApiResponse<List<AdminAuditLogResponse>> response = controller.list("roles", "delete", null, 2, 4);

		assertThat(response.getCode()).isZero();
		assertThat(response.getData()).isSameAs(page);
		assertThat(response.getTotal()).isEqualTo(9L);
	}
}
