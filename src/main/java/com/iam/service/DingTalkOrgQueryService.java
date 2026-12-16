package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.EmailNormalizer;
import com.iam.domain.DingTalkDepartment;
import com.iam.domain.DingTalkUser;
import com.iam.domain.DingTalkUserDepartment;
import com.iam.dto.DingTalkDepartmentQuery;
import com.iam.dto.DingTalkOrgDepartmentResponse;
import com.iam.dto.DingTalkOrgUserResponse;
import com.iam.dto.DingTalkUserQuery;
import com.iam.dto.PageResponse;
import com.iam.mapper.DingTalkDepartmentMapper;
import com.iam.mapper.DingTalkUserDepartmentMapper;
import com.iam.mapper.DingTalkUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 钉钉组织镜像只读查询：全部读本地库，不调用钉钉 API。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DingTalkOrgQueryService {

	private final DingTalkUserMapper userMapper;
	private final DingTalkDepartmentMapper departmentMapper;
	private final DingTalkUserDepartmentMapper userDepartmentMapper;

	public DingTalkOrgUserResponse requireByMobile(String mobile) {
		DingTalkUserQuery q = new DingTalkUserQuery();
		q.setMobiles(requireText(mobile, "mobile"));
		q.setLimit(1);
		return requireOne(userMapper.selectByQuery(q), "手机号");
	}

	public DingTalkOrgUserResponse requireByEmail(String email) {
		DingTalkUserQuery q = new DingTalkUserQuery();
		q.setEmails(EmailNormalizer.normalize(requireText(email, "email")));
		// 取 2 行：LOWER(email) 匹配到多个钉钉员工时报错，不任选一个
		q.setLimit(2);
		return requireUniqueByEmail(userMapper.selectByQuery(q), "邮箱", "email", email);
	}

	public DingTalkOrgUserResponse requireByOrgEmail(String orgEmail) {
		DingTalkUserQuery q = new DingTalkUserQuery();
		q.setOrgEmails(EmailNormalizer.normalize(requireText(orgEmail, "orgEmail")));
		q.setLimit(2);
		return requireUniqueByEmail(userMapper.selectByQuery(q), "企业邮箱", "org_email", orgEmail);
	}

	private DingTalkOrgUserResponse requireUniqueByEmail(List<DingTalkUser> rows, String label, String column,
			String input) {
		if (rows != null && rows.size() > 1) {
			log.warn("DingTalk org mirror lookup by {} rejected: {} (case-insensitive) matches more than one DingTalk "
					+ "employee: {}; refusing to pick one",
					column, input,
					rows.stream()
							.map(u -> "dingtalkUser(dingUserid=" + u.getDingUserid() + ", name=" + u.getName()
									+ ", email=" + u.getEmail() + ", orgEmail=" + u.getOrgEmail()
									+ ", status=" + u.getStatus() + ")")
							.collect(Collectors.joining(", ", "[", "]")));
			throw BusinessException.badRequest("该" + label + "对应多个钉钉员工，请改用 userid / unionId 查询");
		}
		return requireOne(rows, label);
	}

	public DingTalkOrgUserResponse requireByUserid(String dingUserid) {
		DingTalkUserQuery q = new DingTalkUserQuery();
		q.setDingUserids(requireText(dingUserid, "userid"));
		q.setLimit(1);
		return requireOne(userMapper.selectByQuery(q), "userid");
	}

	public DingTalkOrgUserResponse requireByUnionId(String unionId) {
		DingTalkUserQuery q = new DingTalkUserQuery();
		q.setUnionIds(requireText(unionId, "unionId"));
		q.setLimit(1);
		return requireOne(userMapper.selectByQuery(q), "unionId");
	}

	public List<DingTalkOrgUserResponse> listByJobNumber(String jobNumber) {
		DingTalkUserQuery q = new DingTalkUserQuery();
		q.setJobNumbers(requireText(jobNumber, "jobNumber"));
		return toUserResponses(userMapper.selectByQuery(q));
	}

	public List<DingTalkOrgUserResponse> listByMobiles(List<String> mobiles) {
		if (mobiles == null || mobiles.isEmpty()) {
			return List.of();
		}
		DingTalkUserQuery q = new DingTalkUserQuery();
		q.setMobiles(mobiles.stream().filter(StringUtils::hasText).map(String::trim).distinct().toList());
		if (q.getMobiles().isEmpty()) {
			return List.of();
		}
		return toUserResponses(userMapper.selectByQuery(q));
	}

	public List<DingTalkOrgUserResponse> listByEmails(List<String> emails) {
		if (emails == null || emails.isEmpty()) {
			return List.of();
		}
		DingTalkUserQuery q = new DingTalkUserQuery();
		q.setEmails(emails.stream().filter(StringUtils::hasText).map(String::trim).distinct().toList());
		if (q.getEmails().isEmpty()) {
			return List.of();
		}
		return toUserResponses(userMapper.selectByQuery(q));
	}

	public PageResponse<DingTalkOrgUserResponse> searchUsers(String keyword, String status, int page, int size) {
		int safePage = Math.max(page, 1);
		int safeSize = Math.min(Math.max(size, 1), 200);
		DingTalkUserQuery q = new DingTalkUserQuery();
		if (StringUtils.hasText(keyword)) {
			q.setKeyword(keyword.trim());
		}
		if (StringUtils.hasText(status)) {
			q.setStatuses(status.trim());
		}
		q.setOffset((safePage - 1) * safeSize);
		q.setLimit(safeSize);
		long total = userMapper.countByQuery(q);
		return PageResponse.of(toUserResponses(userMapper.selectByQuery(q)), total, safePage, safeSize);
	}

	public List<DingTalkOrgUserResponse> listUsersByDeptId(Long dingDeptId, String status) {
		if (dingDeptId == null) {
			throw BusinessException.badRequest("缺少 deptId");
		}
		List<String> userids = userDepartmentMapper.findUseridsByDingDeptId(dingDeptId);
		if (userids.isEmpty()) {
			return List.of();
		}
		DingTalkUserQuery q = new DingTalkUserQuery();
		q.setDingUserids(userids);
		if (StringUtils.hasText(status)) {
			q.setStatuses(status.trim());
		}
		return toUserResponses(userMapper.selectByQuery(q));
	}

	public DingTalkOrgDepartmentResponse requireDepartment(Long dingDeptId) {
		DingTalkDepartmentQuery q = new DingTalkDepartmentQuery();
		q.setDingDeptIds(dingDeptId);
		q.setLimit(1);
		List<DingTalkDepartment> rows = departmentMapper.selectByQuery(q);
		if (rows.isEmpty()) {
			throw BusinessException.notFound("未找到钉钉部门: " + dingDeptId);
		}
		return toDeptResponse(rows.get(0));
	}

	public List<DingTalkOrgDepartmentResponse> listDepartments(Long parentDingDeptId, String status, String keyword) {
		DingTalkDepartmentQuery q = new DingTalkDepartmentQuery();
		if (parentDingDeptId != null) {
			q.setParentDingDeptIds(parentDingDeptId);
		}
		if (StringUtils.hasText(status)) {
			q.setStatuses(status.trim());
		}
		if (StringUtils.hasText(keyword)) {
			q.setKeyword(keyword.trim());
		}
		return departmentMapper.selectByQuery(q).stream().map(this::toDeptResponse).toList();
	}

	public List<DingTalkOrgDepartmentResponse> listChildren(Long parentDingDeptId, String status) {
		if (parentDingDeptId == null) {
			throw BusinessException.badRequest("缺少 parentDeptId");
		}
		return listDepartments(parentDingDeptId, status, null);
	}

	public List<DingTalkOrgDepartmentResponse> listDepartmentsByIds(List<Long> dingDeptIds) {
		if (dingDeptIds == null || dingDeptIds.isEmpty()) {
			return List.of();
		}
		DingTalkDepartmentQuery q = new DingTalkDepartmentQuery();
		q.setDingDeptIds(dingDeptIds);
		return departmentMapper.selectByQuery(q).stream().map(this::toDeptResponse).toList();
	}

	private DingTalkOrgUserResponse requireOne(List<DingTalkUser> rows, String label) {
		if (rows == null || rows.isEmpty()) {
			throw BusinessException.notFound("本地未找到该" + label + "对应的钉钉员工");
		}
		return toUserResponses(List.of(rows.get(0))).get(0);
	}

	private List<DingTalkOrgUserResponse> toUserResponses(List<DingTalkUser> users) {
		if (users == null || users.isEmpty()) {
			return List.of();
		}
		List<String> ids = users.stream().map(DingTalkUser::getDingUserid).toList();
		Map<String, List<Long>> deptMap = userDepartmentMapper.findByDingUserids(ids).stream()
				.collect(Collectors.groupingBy(
						DingTalkUserDepartment::getDingUserid,
						Collectors.mapping(DingTalkUserDepartment::getDingDeptId, Collectors.toList())));
		return users.stream().map(u -> {
			DingTalkOrgUserResponse r = toUserResponse(u);
			r.setDingDeptIds(deptMap.getOrDefault(u.getDingUserid(), Collections.emptyList()));
			return r;
		}).toList();
	}

	private static DingTalkOrgUserResponse toUserResponse(DingTalkUser u) {
		DingTalkOrgUserResponse r = new DingTalkOrgUserResponse();
		r.setId(u.getId());
		r.setDingUserid(u.getDingUserid());
		r.setUnionId(u.getUnionId());
		r.setOpenId(u.getOpenId());
		r.setName(u.getName());
		r.setMobile(u.getMobile());
		r.setEmail(u.getEmail());
		r.setOrgEmail(u.getOrgEmail());
		r.setJobNumber(u.getJobNumber());
		r.setTitle(u.getTitle());
		r.setAvatar(u.getAvatar());
		r.setHiredDate(u.getHiredDate());
		r.setDingActive(u.getDingActive());
		r.setAdmin(u.getAdmin());
		r.setBoss(u.getBoss());
		r.setStatus(u.getStatus());
		r.setRemark(u.getRemark());
		r.setSyncedAt(u.getSyncedAt());
		r.setCreatedAt(u.getCreatedAt());
		r.setUpdatedAt(u.getUpdatedAt());
		return r;
	}

	private DingTalkOrgDepartmentResponse toDeptResponse(DingTalkDepartment d) {
		DingTalkOrgDepartmentResponse r = new DingTalkOrgDepartmentResponse();
		r.setId(d.getId());
		r.setDingDeptId(d.getDingDeptId());
		r.setParentDingDeptId(d.getParentDingDeptId());
		r.setName(d.getName());
		r.setDeptOrder(d.getDeptOrder());
		r.setStatus(d.getStatus());
		r.setRemark(d.getRemark());
		r.setSyncedAt(d.getSyncedAt());
		r.setCreatedAt(d.getCreatedAt());
		r.setUpdatedAt(d.getUpdatedAt());
		return r;
	}

	private static String requireText(String value, String field) {
		if (!StringUtils.hasText(value)) {
			throw BusinessException.badRequest("缺少 " + field);
		}
		return value.trim();
	}
}
