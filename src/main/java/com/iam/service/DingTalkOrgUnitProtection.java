package com.iam.service;

import java.util.Set;
import java.util.UUID;

/**
 * 正式表映射时需要整体跳过的部门（管理台「钉钉导入组织架构」导入/改过的部门）。
 * 自动同步不改它们的名称、上级、状态、负责人和成员；钉钉侧变化只记为「待确认变更」。
 */
public interface DingTalkOrgUnitProtection {

	Set<UUID> protectedOrgUnitIds(UUID tenantId);
}
