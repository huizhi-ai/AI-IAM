package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.DingTalkUser;
import com.iam.dto.DingTalkUserQuery;
import com.iam.mapper.DingTalkDepartmentMapper;
import com.iam.mapper.DingTalkUserDepartmentMapper;
import com.iam.mapper.DingTalkUserMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DingTalkOrgQueryServiceEmailTest {

	@Mock private DingTalkUserMapper userMapper;
	@Mock private DingTalkDepartmentMapper departmentMapper;
	@Mock private DingTalkUserDepartmentMapper userDepartmentMapper;
	@InjectMocks private DingTalkOrgQueryService service;

	private static DingTalkUser dingUser(String userid, String email) {
		DingTalkUser user = new DingTalkUser();
		user.setDingUserid(userid);
		user.setName(userid);
		user.setEmail(email);
		user.setStatus("ACTIVE");
		return user;
	}

	@Test
	void requireByEmail_normalizesInput_andFetchesTwoRowsToDetectAmbiguity() {
		when(userMapper.selectByQuery(any())).thenReturn(List.of(dingUser("u1", "Ding@Example.com")));

		assertThat(service.requireByEmail("  DING@example.COM ").getDingUserid()).isEqualTo("u1");

		ArgumentCaptor<DingTalkUserQuery> q = ArgumentCaptor.forClass(DingTalkUserQuery.class);
		verify(userMapper).selectByQuery(q.capture());
		assertThat(q.getValue().getEmails()).containsExactly("ding@example.com");
		assertThat(q.getValue().getLimit()).isEqualTo(2);
	}

	@Test
	void requireByEmail_multipleEmployees_failsInsteadOfPicking() {
		when(userMapper.selectByQuery(any()))
				.thenReturn(List.of(dingUser("u1", "dup@example.com"), dingUser("u2", "DUP@example.com")));

		assertThatThrownBy(() -> service.requireByEmail("dup@example.com"))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("对应多个钉钉员工");
	}

	@Test
	void requireByOrgEmail_multipleEmployees_failsInsteadOfPicking() {
		when(userMapper.selectByQuery(any()))
				.thenReturn(List.of(dingUser("u1", null), dingUser("u2", null)));

		assertThatThrownBy(() -> service.requireByOrgEmail("Org@Example.com"))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("对应多个钉钉员工");
	}
}
