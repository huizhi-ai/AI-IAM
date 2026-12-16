package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.Agent;
import com.iam.domain.AgentApiKey;
import com.iam.domain.App;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserExternalId;
import com.iam.dto.AccessDiagnosticResponse;
import com.iam.dto.AccessDiagnosticResponse.CheckItem;
import com.iam.dto.GatewayScopeItem;
import com.iam.mapper.AgentApiKeyMapper;
import com.iam.mapper.AgentMapper;
import com.iam.mapper.AppMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserExternalIdMapper;
import com.iam.mapper.UserMapper;
import com.iam.security.PlatformAdminAuthorization;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 权限链路一键诊断服务：一次性排查租户、Agent 状态、代办人、产品开通、外部 ID 映射与可授 Scope，消除排障黑盒。
 */
@Service
@RequiredArgsConstructor
public class AccessDiagnosticService {

	private final PlatformAdminAuthorization authorization;
	private final TenantMapper tenantMapper;
	private final AgentMapper agentMapper;
	private final AgentApiKeyMapper agentApiKeyMapper;
	private final UserMapper userMapper;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final AppMapper appMapper;
	private final UserAppAssignmentMapper userAppAssignmentMapper;
	private final UserExternalIdMapper userExternalIdMapper;
	private final AgentApiKeyService agentApiKeyService;

	public AccessDiagnosticResponse diagnoseAgentAccess(UUID tenantId, UUID agentId, UUID userId, String audience) {
		authorization.requireTenantAccess(tenantId);
		String aud = StringUtils.hasText(audience) ? audience.trim().toLowerCase(Locale.ROOT) : "mcp";
		if (!"ai".equals(aud) && !"mcp".equals(aud)) {
			throw BusinessException.badRequest("audience must be ai or mcp");
		}

		AccessDiagnosticResponse resp = new AccessDiagnosticResponse();
		resp.setTenantId(tenantId);
		resp.setAudience(aud);

		Tenant tenant = tenantMapper.findById(tenantId);
		if (tenant == null) {
			throw BusinessException.notFound("Tenant not found");
		}
		resp.setTenantStatus(tenant.getStatus());
		boolean tenantOk = "ACTIVE".equals(tenant.getStatus());
		resp.getChecks().add(new CheckItem("tenant", "租户状态", tenantOk,
				tenantOk ? "PASS" : "FAIL",
				tenantOk ? "租户处于 ACTIVE" : "租户已停用，所有凭证将被拦截"));

		Agent agent = null;
		UUID effectiveUserId = userId;
		if (agentId != null) {
			agent = agentMapper.findById(agentId);
			if (agent == null || !tenantId.equals(agent.getTenantId())) {
				throw BusinessException.notFound("Agent not found");
			}
			resp.setAgentId(agent.getId());
			resp.setAgentCode(agent.getCode());
			resp.setAgentStatus(agent.getStatus());
			resp.setDelegationMode(agent.getDelegationMode());
			boolean agentOk = "ACTIVE".equals(agent.getStatus());
			resp.getChecks().add(new CheckItem("agent", "智能体状态", agentOk,
					agentOk ? "PASS" : "FAIL",
					agentOk ? "智能体 " + agent.getCode() + " 有效（模式：" + agent.getDelegationMode() + "）"
							: "智能体已停用"));
			if (effectiveUserId == null && "ON_BEHALF_OF".equals(agent.getDelegationMode())) {
				effectiveUserId = agent.getActingUserId();
			}
		}

		resp.setActingUserId(effectiveUserId);
		boolean actingUserOk = true;
		if (effectiveUserId != null) {
			User u = userMapper.findById(effectiveUserId);
			resp.setActingUserStatus(u == null ? "MISSING" : u.getStatus());
			TenantMembership m = tenantMembershipMapper.findByTenantIdAndUserId(tenantId, effectiveUserId);
			resp.setMembershipStatus(m == null ? "MISSING" : m.getStatus());
			actingUserOk = u != null && "ACTIVE".equals(u.getStatus()) && m != null && "ACTIVE".equals(m.getStatus());
			resp.getChecks().add(new CheckItem("acting_user", "代办员工与租户成员资格", actingUserOk,
					actingUserOk ? "PASS" : "FAIL",
					actingUserOk ? "代办员工有效且属于当前租户"
							: "代办员工不存在/停用或非本租户活跃成员"));
		}
		else if ("mcp".equals(aud)) {
			actingUserOk = false;
			resp.getChecks().add(new CheckItem("acting_user", "MCP 代办员工绑定", false, "FAIL",
					"未指定代办员工。需要按人映射外部 ID 的 MCP 工具，不绑人调用会失败"));
		}
		else {
			resp.getChecks().add(new CheckItem("acting_user", "代办员工（AI 网关可选）", true, "PASS",
					"AI 模型网关支持租户级自主调用"));
		}

		List<String> boundSystems = new ArrayList<>();
		if (effectiveUserId != null) {
			for (UserExternalId ext : userExternalIdMapper.findByUserId(effectiveUserId)) {
				if (tenantId.equals(ext.getTenantId())) {
					boundSystems.add(ext.getSystem());
				}
			}
		}
		resp.setExternalSystemsBound(boundSystems.stream().distinct().sorted().toList());

		if ("mcp".equals(aud)) {
			List<App> apps = appMapper.findByTenantId(tenantId);
			if (apps != null) {
				for (App app : apps) {
					if (app != null && StringUtils.hasText(app.getCode())) {
						checkAppAndExternalId(resp, tenantId, effectiveUserId, app.getCode(), boundSystems);
					}
				}
			}
		}

		List<GatewayScopeItem> catalog = agentApiKeyService.listScopeCatalog(tenantId, aud, effectiveUserId, agentId);
		List<String> entitled = catalog.stream().filter(GatewayScopeItem::isEntitled).map(GatewayScopeItem::getCode).toList();
		resp.setEntitledScopes(entitled);
		boolean hasScope = !entitled.isEmpty();
		resp.getChecks().add(new CheckItem("scopes", "网关可授 Scope", hasScope,
				hasScope ? "PASS" : "FAIL",
				hasScope ? "可授予：" + String.join(", ", entitled) : "当前条件下无可授予的任何 Scope"));

		if (agentId != null) {
			long activeKeys = agentApiKeyMapper.findByAgentId(agentId).stream()
					.filter(k -> Boolean.TRUE.equals(k.getEnabled()) && k.getRevokedAt() == null && aud.equals(k.getAudience()))
					.count();
			resp.getChecks().add(new CheckItem("keys", "有效 API Key", activeKeys > 0,
					activeKeys > 0 ? "PASS" : "WARN",
					activeKeys > 0 ? "当前存在 " + activeKeys + " 把有效 " + aud + " 密钥"
							: "尚未为该智能体签发 " + aud + " 密钥"));
		}

		boolean allPass = resp.getChecks().stream().noneMatch(c -> "FAIL".equals(c.getSeverity()));
		resp.setReady(allPass);
		return resp;
	}

	private void checkAppAndExternalId(AccessDiagnosticResponse resp, UUID tenantId, UUID userId,
			String appCode, List<String> boundSystems) {
		App app = appMapper.findByTenantIdAndCode(tenantId, appCode);
		boolean appEnabled = app != null && Boolean.TRUE.equals(app.getEnabled());
		boolean assigned = appEnabled && (userId == null
				|| userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(tenantId, userId, app.getId()) != null);
		boolean hasExt = userId != null && boundSystems.contains(appCode);
		if (!appEnabled) {
			resp.getChecks().add(new CheckItem("app_" + appCode, "应用 " + appCode, false, "WARN",
					"租户未开通或停用应用 " + appCode + "，对应 MCP 工具将不可用"));
			return;
		}
		if (!assigned) {
			resp.getChecks().add(new CheckItem("app_" + appCode, "应用 " + appCode, false, "WARN",
					"代办人未分配应用 " + appCode + "，不能授予/验证 agent." + appCode + ".*"));
			return;
		}
		resp.getChecks().add(new CheckItem("app_" + appCode, "应用 " + appCode, hasExt,
				hasExt ? "PASS" : "FAIL",
				hasExt ? "已开通 " + appCode + " 且已绑定外部 ID"
						: "已开通 " + appCode + "，但代办人缺少 " + appCode + " 外部 ID（user_external_ids），调 MCP 工具会 403"));
	}
}
