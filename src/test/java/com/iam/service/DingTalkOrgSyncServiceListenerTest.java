package com.iam.service;

import com.iam.client.DingTalkClient;
import com.iam.client.dingtalk.DingTalkDeptInfo;
import com.iam.client.dingtalk.DingTalkUserListPage;
import com.iam.config.DingTalkProperties;
import com.iam.domain.DingTalkOrgSyncRun;
import com.iam.dto.DingTalkOrgSyncRunResponse;
import com.iam.mapper.DingTalkDepartmentMapper;
import com.iam.mapper.DingTalkOrgSyncRunMapper;
import com.iam.mapper.DingTalkUserDepartmentMapper;
import com.iam.mapper.DingTalkUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 新增的同步扩展点：触发人、正式表映射统计、导入部门变更检测回调；不改变原有同步结果。 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DingTalkOrgSyncServiceListenerTest {

	@Mock private DingTalkProperties properties;
	@Mock private DingTalkClient dingTalkClient;
	@Mock private DingTalkDepartmentMapper departmentMapper;
	@Mock private DingTalkUserMapper userMapper;
	@Mock private DingTalkUserDepartmentMapper userDepartmentMapper;
	@Mock private DingTalkOrgSyncRunMapper syncRunMapper;
	@Mock private DingTalkOrgFormalMappingService formalMappingService;

	private DingTalkOrgSyncService service;

	@BeforeEach
	void setUp() {
		service = new DingTalkOrgSyncService(properties, dingTalkClient, departmentMapper, userMapper,
				userDepartmentMapper, syncRunMapper, formalMappingService);
		when(properties.isOrgSyncConfigured()).thenReturn(true);
		when(properties.getOrgSyncUserPageSize()).thenReturn(100);
		when(syncRunMapper.findLatestRunning()).thenReturn(null);
		DingTalkDeptInfo root = new DingTalkDeptInfo();
		root.setDeptId(1L);
		root.setName("根部门");
		when(dingTalkClient.getDepartment(eq(1L), any(), any())).thenReturn(root);
		when(dingTalkClient.listSubDepartments(anyLong(), any(), any())).thenReturn(List.of());
		DingTalkUserListPage empty = new DingTalkUserListPage();
		empty.setUsers(List.of());
		empty.setHasMore(false);
		when(dingTalkClient.listUsersByDept(anyLong(), anyLong(), anyInt(), any(), any())).thenReturn(empty);
		when(departmentMapper.selectByQuery(any())).thenReturn(List.of());
	}

	@Test
	void manualTriggerRecordsWhoAndListenerPendingCount() {
		service.setListeners(List.of((runId, trigger) -> 3));
		UUID admin = UUID.randomUUID();

		DingTalkOrgSyncRunResponse resp = service.syncManual(admin, "管理员");

		assertThat(resp.getStatus()).isEqualTo("SUCCESS");
		assertThat(resp.getTriggeredBy()).isEqualTo(admin);
		assertThat(resp.getTriggeredByName()).isEqualTo("管理员");
		assertThat(resp.getPendingChanges()).isEqualTo(3);
		assertThat(resp.getErrorMessage()).contains("3 条钉钉变更");
		ArgumentCaptor<DingTalkOrgSyncRun> inserted = ArgumentCaptor.forClass(DingTalkOrgSyncRun.class);
		verify(syncRunMapper).insert(inserted.capture());
		assertThat(inserted.getValue().getTriggeredBy()).isEqualTo(admin);
	}

	@Test
	void listenerFailureDoesNotFailTheSync() {
		service.setListeners(List.of((runId, trigger) -> {
			throw new IllegalStateException("boom");
		}));

		DingTalkOrgSyncRun run = service.sync(DingTalkOrgSyncService.TRIGGER_SCHEDULED);

		assertThat(run.getStatus()).isEqualTo("SUCCESS");
		assertThat(run.getErrorMessage()).contains("同步后处理失败").contains("boom");
		verify(syncRunMapper, atLeastOnce()).update(any());
	}

	@Test
	void withoutListenersNothingExtraIsRecorded() {
		DingTalkOrgSyncRun run = service.sync(DingTalkOrgSyncService.TRIGGER_SCHEDULED);

		assertThat(run.getStatus()).isEqualTo("SUCCESS");
		assertThat(run.getPendingChanges()).isNull();
		assertThat(run.getTriggeredBy()).isNull();
		assertThat(run.getUnitsCreated()).isNull();
	}

	@Test
	void formalMappingStatsAreStoredOnTheRun() {
		when(properties.isOrgSyncFormalMappingEnabled()).thenReturn(true);
		when(properties.getOrgSyncFormalTenantCode()).thenReturn("demo");
		when(formalMappingService.map(any(), eq("demo"))).thenReturn(
				new DingTalkOrgFormalMappingService.MappingStats(2, 1, 0, 0, 5, 1, 4, 0, 1, List.of()));

		DingTalkOrgSyncRun run = service.sync(DingTalkOrgSyncService.TRIGGER_SCHEDULED);

		assertThat(run.getUnitsCreated()).isEqualTo(2);
		assertThat(run.getUnitsUpdated()).isEqualTo(1);
		assertThat(run.getUsersMatched()).isEqualTo(5);
		assertThat(run.getMembershipsAdded()).isEqualTo(4);
	}
}
