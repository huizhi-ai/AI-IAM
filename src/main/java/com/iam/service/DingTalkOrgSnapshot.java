package com.iam.service;

import com.iam.client.dingtalk.DingTalkDeptInfo;
import com.iam.client.dingtalk.DingTalkOrgUserInfo;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 一次镜像同步拉到的钉钉组织快照，供正式表映射使用（只读）。
 *
 * @param depts               全量部门（含根部门），按 BFS 顺序，保证父部门先于子部门
 * @param users               全量员工，key = 钉钉 userid
 * @param userDeptIds         员工所在部门 id（按钉钉返回顺序）
 * @param deptLeaderUserids   每个部门的主管 userid（来自 user/list 的 leader=true），按员工在 user/list 中首次出现的顺序；
 *                            无主管为空列表
 */
public record DingTalkOrgSnapshot(
		Map<Long, DingTalkDeptInfo> depts,
		Map<String, DingTalkOrgUserInfo> users,
		Map<String, Set<Long>> userDeptIds,
		Map<Long, List<String>> deptLeaderUserids) {
}
