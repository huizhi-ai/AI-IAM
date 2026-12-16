package com.iam.service;

import java.util.UUID;

/**
 * 钉钉组织镜像同步成功（镜像表已更新、正式表映射已结束）后的扩展点。
 * 实现方不得调用钉钉接口；抛异常只会记入同步记录说明，不影响同步结果。
 */
public interface DingTalkOrgSyncListener {

	/** @return 本次新产生的需要管理员关注的条目数（如待确认变更），没有返回 0 */
	int afterMirrorSynced(UUID runId, String triggerType);
}
