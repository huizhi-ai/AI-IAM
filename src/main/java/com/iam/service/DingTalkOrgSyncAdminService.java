package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.config.DingTalkProperties;
import com.iam.domain.DingTalkOrgSyncRun;
import com.iam.domain.User;
import com.iam.dto.DingTalkOrgSyncRunResponse;
import com.iam.dto.DingTalkOrgSyncStatusResponse;
import com.iam.dto.DingTalkOrgSyncTriggerResponse;
import com.iam.dto.PageResponse;
import com.iam.mapper.DingTalkOrgImportMapper;
import com.iam.mapper.DingTalkOrgSyncRunMapper;
import com.iam.mapper.UserMapper;
import com.iam.security.AuthContext;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 管理台「钉钉组织架构同步」：定时任务信息、同步记录、手动触发（后台执行，一次只跑一个）。
 * 同步本身完全复用 {@link DingTalkOrgSyncService}（镜像 + 可选正式表映射 + 限流重试），这里不改它的行为。
 */
@Slf4j
@Service
public class DingTalkOrgSyncAdminService {

	private final DingTalkProperties properties;
	private final DingTalkOrgSyncService syncService;
	private final DingTalkOrgSyncRunMapper syncRunMapper;
	private final DingTalkOrgImportMapper importMapper;
	private final UserMapper userMapper;
	private final Clock clock;
	private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "dingtalk-org-sync-manual");
		t.setDaemon(true);
		return t;
	});
	/** 本进程管理台触发的同步是否还在排队/执行。 */
	private final AtomicBoolean submitted = new AtomicBoolean(false);

	@Autowired
	public DingTalkOrgSyncAdminService(DingTalkProperties properties, DingTalkOrgSyncService syncService,
			DingTalkOrgSyncRunMapper syncRunMapper, DingTalkOrgImportMapper importMapper, UserMapper userMapper) {
		this(properties, syncService, syncRunMapper, importMapper, userMapper, Clock.systemDefaultZone());
	}

	DingTalkOrgSyncAdminService(DingTalkProperties properties, DingTalkOrgSyncService syncService,
			DingTalkOrgSyncRunMapper syncRunMapper, DingTalkOrgImportMapper importMapper, UserMapper userMapper,
			Clock clock) {
		this.properties = properties;
		this.syncService = syncService;
		this.syncRunMapper = syncRunMapper;
		this.importMapper = importMapper;
		this.userMapper = userMapper;
		this.clock = clock;
	}

	@PreDestroy
	void shutdown() {
		executor.shutdownNow();
	}

	public DingTalkOrgSyncStatusResponse status() {
		DingTalkOrgSyncStatusResponse r = new DingTalkOrgSyncStatusResponse();
		r.setOrgSyncEnabled(properties.isOrgSyncEnabled());
		r.setConfigured(properties.isOrgSyncConfigured());
		r.setCron(properties.getOrgSyncCron());
		r.setZone(properties.getOrgSyncZone());
		r.setFormalMappingEnabled(properties.isOrgSyncFormalMappingEnabled());
		r.setFormalTenantCode(properties.getOrgSyncFormalTenantCode());
		r.setApiIntervalMs(properties.getOrgSyncApiIntervalMs());
		r.setManualQuietMinutes(Math.max(0, properties.getOrgSyncManualQuietMinutes()));
		r.setInQuietWindow(inQuietWindow());
		fillSchedule(r);
		DingTalkOrgSyncRun running = syncRunMapper.findLatestRunning();
		r.setRunning(running != null || submitted.get() || syncService.isRunningLocally());
		r.setRunningRun(DingTalkOrgSyncService.toRunResponse(running));
		r.setLatestRun(DingTalkOrgSyncService.toRunResponse(syncRunMapper.findLatest()));
		r.setLatestSuccessRun(DingTalkOrgSyncService.toRunResponse(syncRunMapper.findLatestByStatus("SUCCESS")));
		r.setPendingChangeCount(importMapper.countPendingChanges(null, "PENDING"));
		return r;
	}

	/** 定时任务需同时满足：同步已启用并配置、cron 不是 "-"；下次执行时间按 cron + 时区计算。 */
	void fillSchedule(DingTalkOrgSyncStatusResponse r) {
		String cron = properties.getOrgSyncCron();
		boolean cronOn = StringUtils.hasText(cron) && !"-".equals(cron.trim());
		r.setScheduleEnabled(cronOn && properties.isOrgSyncConfigured());
		if (!cronOn) {
			return;
		}
		try {
			ZoneId zone = ZoneId.of(StringUtils.hasText(properties.getOrgSyncZone()) ? properties.getOrgSyncZone()
					: "Asia/Shanghai");
			ZonedDateTime next = CronExpression.parse(cron.trim()).next(ZonedDateTime.now(clock.withZone(zone)));
			r.setNextRunAt(next == null ? null : next.toOffsetDateTime());
		}
		catch (RuntimeException ex) {
			r.setScheduleError("cron 无法解析: " + ex.getMessage());
		}
	}

	/** 当前是否处在整点/半点前后 quiet 分钟内（按定时任务时区）。 */
	boolean inQuietWindow() {
		int quiet = Math.max(0, properties.getOrgSyncManualQuietMinutes());
		if (quiet == 0) {
			return false;
		}
		// 按同步时区（iam.dingtalk.org-sync-zone）算分钟，不依赖服务器 / 容器默认时区（半点时区下才有差别）
		int minute = ZonedDateTime.now(clock.withZone(syncZone())).getMinute();
		int distance = Math.min(minute % 30, 30 - (minute % 30));
		return distance <= quiet;
	}

	private ZoneId syncZone() {
		String zone = properties.getOrgSyncZone();
		try {
			return StringUtils.hasText(zone) ? ZoneId.of(zone.trim()) : ZoneId.of("Asia/Shanghai");
		}
		catch (RuntimeException ex) {
			log.warn("DingTalk org sync admin: invalid iam.dingtalk.org-sync-zone={}, falling back to Asia/Shanghai: {}",
					zone, ex.getMessage());
			return ZoneId.of("Asia/Shanghai");
		}
	}

	public PageResponse<DingTalkOrgSyncRunResponse> runs(String triggerType, String status, int page, int size) {
		int p = Math.max(page, 1);
		int s = size <= 0 ? 20 : Math.min(size, 100);
		String t = StringUtils.hasText(triggerType) ? triggerType.trim().toUpperCase() : null;
		String st = StringUtils.hasText(status) ? status.trim().toUpperCase() : null;
		return PageResponse.of(syncRunMapper.findPage(t, st, (p - 1) * s, s).stream()
				.map(DingTalkOrgSyncService::toRunResponse).toList(), syncRunMapper.count(t, st), p, s);
	}

	public DingTalkOrgSyncRunResponse run(UUID id) {
		DingTalkOrgSyncRun run = syncRunMapper.findById(id);
		if (run == null) {
			throw BusinessException.notFound("同步记录不存在");
		}
		return DingTalkOrgSyncService.toRunResponse(run);
	}

	/**
	 * 手动触发：校验后交给后台单线程执行，立即返回；页面轮询状态/记录。
	 * 一次只跑一个：本进程排队中/执行中、或库里已有 RUNNING 记录（含其他副本）时拒绝。
	 */
	public DingTalkOrgSyncTriggerResponse trigger() {
		UUID operator = AuthContext.getUserId();
		String operatorName = operatorName(operator);
		if (!properties.isOrgSyncConfigured()) {
			throw rejected(operator, operatorName, "check-config", "钉钉组织同步未启用或未配置 clientId/clientSecret");
		}
		if (inQuietWindow()) {
			throw rejected(operator, operatorName, "check-quiet-window", "整点/半点前后 "
					+ properties.getOrgSyncManualQuietMinutes() + " 分钟是钉钉限流高峰（全公司共用额度），请错开后再手动同步");
		}
		DingTalkOrgSyncRun running = syncRunMapper.findLatestRunning();
		if (running != null || syncService.isRunningLocally()) {
			throw rejected(operator, operatorName, "check-running", "已有同步在执行"
					+ (running == null ? "" : "（开始于 " + running.getStartedAt() + "）") + "，请等它结束");
		}
		if (!submitted.compareAndSet(false, true)) {
			throw rejected(operator, operatorName, "check-running", "已有手动同步在排队或执行，请等它结束");
		}
		try {
			executor.submit(() -> runManual(operator, operatorName));
		}
		catch (RuntimeException ex) {
			submitted.set(false);
			log.error("DingTalk org sync manual trigger failed: operator={} ({}) tenant={} step=submit reason={}",
					operator, operatorName, properties.getOrgSyncFormalTenantCode(), ex.getMessage(), ex);
			throw BusinessException.badRequest("提交同步任务失败: " + ex.getMessage());
		}
		log.info("DingTalk org sync manual trigger accepted: operator={} ({})", operator, operatorName);
		return new DingTalkOrgSyncTriggerResponse(true, "已开始同步，完成后在「同步记录」查看结果");
	}

	private void runManual(UUID operator, String operatorName) {
		try {
			DingTalkOrgSyncRunResponse run = syncService.syncManual(operator, operatorName);
			log.info("DingTalk org sync manual run done: operator={} ({}) runId={} status={}", operator, operatorName,
					run == null ? null : run.getId(), run == null ? null : run.getStatus());
		}
		catch (RuntimeException ex) {
			// 失败原因已由 DingTalkOrgSyncService 写入同步记录并打印
			log.error("DingTalk org sync manual run failed: operator={} ({}) dingtalkApp={} tenant={} step=manual-sync "
							+ "reason={}", operator, operatorName, properties.getClientId(),
					properties.getOrgSyncFormalTenantCode(), ex.getMessage());
		}
		finally {
			submitted.set(false);
		}
	}

	private BusinessException rejected(UUID operator, String operatorName, String step, String reason) {
		log.warn("DingTalk org sync manual trigger rejected: operator={} ({}) tenant={} step={} reason={}", operator,
				operatorName, properties.getOrgSyncFormalTenantCode(), step, reason);
		return BusinessException.badRequest(reason);
	}

	private String operatorName(UUID operator) {
		if (operator == null) {
			return null;
		}
		User u = userMapper.findById(operator);
		return u == null ? null : (StringUtils.hasText(u.getDisplayName()) ? u.getDisplayName() : u.getEmail());
	}
}
