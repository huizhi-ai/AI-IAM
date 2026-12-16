package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.DingTalkDepartment;
import com.iam.domain.DingTalkUser;
import com.iam.domain.DingTalkUserDepartment;
import com.iam.dto.DingTalkOrgDepartmentResponse;
import com.iam.dto.DingTalkOrgUserResponse;
import com.iam.dto.PageResponse;
import com.iam.mapper.DingTalkDepartmentMapper;
import com.iam.mapper.DingTalkUserDepartmentMapper;
import com.iam.mapper.DingTalkUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DingTalkOrgQueryServiceTest {

	@Mock
	private DingTalkUserMapper userMapper;
	@Mock
	private DingTalkDepartmentMapper departmentMapper;
	@Mock
	private DingTalkUserDepartmentMapper userDepartmentMapper;

	private DingTalkOrgQueryService service;

	@BeforeEach
	void setUp() {
		service = new DingTalkOrgQueryService(userMapper, departmentMapper, userDepartmentMapper);
	}

	@Test
	void requireByMobile_returnsUserWithDeptIds() {
		DingTalkUser u = sampleUser("u-1", "张三");
		when(userMapper.selectByQuery(any())).thenReturn(List.of(u));
		DingTalkUserDepartment rel = new DingTalkUserDepartment();
		rel.setDingUserid("u-1");
		rel.setDingDeptId(100L);
		when(userDepartmentMapper.findByDingUserids(List.of("u-1"))).thenReturn(List.of(rel));

		DingTalkOrgUserResponse resp = service.requireByMobile(" 13800000001 ");

		assertThat(resp.getDingUserid()).isEqualTo("u-1");
		assertThat(resp.getDingDeptIds()).containsExactly(100L);
	}

	@Test
	void requireByMobile_throwsWhenBlankOrNotFound() {
		assertThatThrownBy(() -> service.requireByMobile("   "))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("缺少 mobile");

		when(userMapper.selectByQuery(any())).thenReturn(List.of());
		assertThatThrownBy(() -> service.requireByMobile("13800000001"))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("本地未找到该手机号对应的钉钉员工");
	}

	@Test
	void requireByEmail_orgEmail_userid_unionId_work() {
		DingTalkUser u = sampleUser("u-2", "李四");
		when(userMapper.selectByQuery(any())).thenReturn(List.of(u));
		when(userDepartmentMapper.findByDingUserids(any())).thenReturn(List.of());

		assertThat(service.requireByEmail("a@b.com").getDingUserid()).isEqualTo("u-2");
		assertThat(service.requireByOrgEmail("a@org.com").getDingUserid()).isEqualTo("u-2");
		assertThat(service.requireByUserid("u-2").getDingUserid()).isEqualTo("u-2");
		assertThat(service.requireByUnionId("union-2").getDingUserid()).isEqualTo("u-2");
	}

	@Test
	void listByJobNumber_andBatchMobilesEmails_handleEmptyAndResults() {
		assertThat(service.listByMobiles(List.of())).isEmpty();
		assertThat(service.listByMobiles(List.of("  "))).isEmpty();
		assertThat(service.listByEmails(null)).isEmpty();

		DingTalkUser u = sampleUser("u-3", "王五");
		when(userMapper.selectByQuery(any())).thenReturn(List.of(u));
		when(userDepartmentMapper.findByDingUserids(any())).thenReturn(List.of());

		assertThat(service.listByJobNumber("J001")).hasSize(1);
		assertThat(service.listByMobiles(List.of("13900000000"))).hasSize(1);
		assertThat(service.listByEmails(List.of("w@b.com"))).hasSize(1);
	}

	@Test
	void searchUsers_andListUsersByDeptId_work() {
		DingTalkUser u = sampleUser("u-4", "赵六");
		when(userMapper.countByQuery(any())).thenReturn(1L);
		when(userMapper.selectByQuery(any())).thenReturn(List.of(u));
		when(userDepartmentMapper.findByDingUserids(any())).thenReturn(List.of());

		PageResponse<DingTalkOrgUserResponse> page = service.searchUsers("赵", "ACTIVE", 1, 20);
		assertThat(page.getTotal()).isEqualTo(1L);
		assertThat(page.getItems()).hasSize(1);

		assertThatThrownBy(() -> service.listUsersByDeptId(null, null))
				.isInstanceOf(BusinessException.class);

		when(userDepartmentMapper.findUseridsByDingDeptId(10L)).thenReturn(List.of("u-4"));
		assertThat(service.listUsersByDeptId(10L, "ACTIVE")).hasSize(1);
	}

	@Test
	void departmentQueries_workAndValidate() {
		DingTalkDepartment d = new DingTalkDepartment();
		d.setId(UUID.randomUUID());
		d.setDingDeptId(10L);
		d.setName("研发部");
		d.setStatus("ACTIVE");
		when(departmentMapper.selectByQuery(any())).thenReturn(List.of(d));

		DingTalkOrgDepartmentResponse dept = service.requireDepartment(10L);
		assertThat(dept.getName()).isEqualTo("研发部");

		assertThat(service.listDepartments(1L, "ACTIVE", "研")).hasSize(1);
		assertThat(service.listChildren(1L, "ACTIVE")).hasSize(1);
		assertThat(service.listDepartmentsByIds(List.of(10L))).hasSize(1);
		assertThat(service.listDepartmentsByIds(List.of())).isEmpty();

		assertThatThrownBy(() -> service.listChildren(null, null))
				.isInstanceOf(BusinessException.class);
	}

	private static DingTalkUser sampleUser(String userid, String name) {
		DingTalkUser u = new DingTalkUser();
		u.setId(UUID.randomUUID());
		u.setDingUserid(userid);
		u.setName(name);
		u.setStatus("ACTIVE");
		return u;
	}
}
