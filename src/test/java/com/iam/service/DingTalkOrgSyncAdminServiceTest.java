package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.config.DingTalkProperties;
import com.iam.domain.DingTalkOrgSyncRun;
import com.iam.dto.DingTalkOrgSyncStatusResponse;
import com.iam.mapper.DingTalkOrgImportMapper;
import com.iam.mapper.DingTalkOrgSyncRunMapper;
import com.iam.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DingTalkOrgSyncAdminServiceTest {

	private static final ZoneId SH = ZoneId.of("Asia/Shanghai");

	private DingTalkProperties properties;
	private DingTalkOrgSyncService syncService;
	private DingTalkOrgSyncRunMapper runMapper;
	private DingTalkOrgImportMapper importMapper;

	@BeforeEach
	void setUp() {
		properties = new DingTalkProperties();
		properties.setOrgSyncEnabled(true);
		properties.setClientId("app");
		properties.setClientSecret("not-a-real-secret");
		syncService = mock(DingTalkOrgSyncService.class);
		runMapper = mock(DingTalkOrgSyncRunMapper.class);
		importMapper = mock(DingTalkOrgImportMapper.class);
	}

	private DingTalkOrgSyncAdminService at(String isoLocal) {
		Instant instant = java.time.LocalDateTime.parse(isoLocal).atZone(SH).toInstant();
		return new DingTalkOrgSyncAdminService(properties, syncService, runMapper, importMapper, mock(UserMapper.class),
				Clock.fixed(instant, SH));
	}

	@Test
	void statusShowsWeeklyCronNextRunAndFlagsWithoutSecret() {
		DingTalkOrgSyncStatusResponse s = at("2026-11-23T17:40:00").status();

		assertThat(s.getCron()).isEqualTo("0 17 6 * * MON");
		assertThat(s.isScheduleEnabled()).isTrue();
		assertThat(s.getNextRunAt()).isEqualTo(OffsetDateTime.parse("2026-11-30T06:17:00+08:00"));
		assertThat(s.isFormalMappingEnabled()).isFalse();
		assertThat(s.isConfigured()).isTrue();
		assertThat(s.toString()).doesNotContain("not-a-real-secret");
	}

	@Test
	void cronDashDisablesSchedule() {
		properties.setOrgSyncCron("-");
		DingTalkOrgSyncStatusResponse s = at("2026-11-23T17:40:00").status();
		assertThat(s.isScheduleEnabled()).isFalse();
		assertThat(s.getNextRunAt()).isNull();
	}

	@Test
	void quietWindowAroundWholeAndHalfHours() {
		assertThat(at("2026-11-23T17:56:00").inQuietWindow()).isTrue();
		assertThat(at("2026-11-23T18:04:59").inQuietWindow()).isTrue();
		assertThat(at("2026-11-23T18:25:00").inQuietWindow()).isTrue();
		assertThat(at("2026-11-23T18:17:00").inQuietWindow()).isFalse();
		assertThat(at("2026-11-23T18:47:00").inQuietWindow()).isFalse();
		properties.setOrgSyncManualQuietMinutes(0);
		assertThat(at("2026-11-23T18:00:00").inQuietWindow()).isFalse();
	}

	@Test
	void triggerRejectsInQuietWindowWhenRunningOrNotConfigured() {
		assertThatThrownBy(() -> at("2026-11-23T18:02:00").trigger())
				.isInstanceOf(BusinessException.class).hasMessageContaining("整点/半点");

		DingTalkOrgSyncRun running = new DingTalkOrgSyncRun();
		running.setId(UUID.randomUUID());
		running.setStartedAt(OffsetDateTime.now());
		when(runMapper.findLatestRunning()).thenReturn(running);
		assertThatThrownBy(() -> at("2026-11-23T18:17:00").trigger())
				.isInstanceOf(BusinessException.class).hasMessageContaining("已有同步在执行");

		properties.setOrgSyncEnabled(false);
		assertThatThrownBy(() -> at("2026-11-23T18:17:00").trigger())
				.isInstanceOf(BusinessException.class).hasMessageContaining("未启用");
		verify(syncService, never()).syncManual(any(), any());
	}

	@Test
	void triggerRunsInBackgroundWithOperator() {
		DingTalkOrgSyncAdminService svc = at("2026-11-23T18:17:00");
		assertThat(svc.trigger().isAccepted()).isTrue();
		verify(syncService, timeout(2000)).syncManual(any(), any());
	}

	/** 建议 10：静默窗口按 orgSyncZone 计算，而不是 clock / 服务器默认时区。 */
	@Test
	void quietWindowUsesOrgSyncZoneNotClockZone() {
		// 时钟按 UTC，同步时区设为 Asia/Kathmandu（UTC+5:45），分钟数与 UTC 差 45
		properties.setOrgSyncZone("Asia/Kathmandu");
		// UTC 10:00（按 UTC 算在窗口）= 加德满都 15:45 → 不在窗口
		assertThat(utcAt("2026-11-23T10:00:00").inQuietWindow()).isFalse();
		// UTC 10:15（按 UTC 算不在窗口）= 加德满都 16:00 → 在窗口
		assertThat(utcAt("2026-11-23T10:15:00").inQuietWindow()).isTrue();
	}

	private DingTalkOrgSyncAdminService utcAt(String isoUtc) {
		ZoneId utc = ZoneId.of("UTC");
		Instant instant = java.time.LocalDateTime.parse(isoUtc).atZone(utc).toInstant();
		return new DingTalkOrgSyncAdminService(properties, syncService, runMapper, importMapper, mock(UserMapper.class),
				Clock.fixed(instant, utc));
	}
}
