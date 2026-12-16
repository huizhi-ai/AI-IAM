package com.mcpgateway.audit;

import com.mcpgateway.security.IamPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class ToolAuditService {

	private final ToolCallEventMapper mapper;

	public void record(IamPrincipal principal, String toolName, String argumentsJson, boolean success, String error) {
		try {
			ToolCallEvent event = new ToolCallEvent();
			event.setTenantId(principal.tenantId());
			event.setUserId(principal.subject());
			event.setAgentId(principal.agentId());
			event.setAgentCode(principal.agentCode());
			event.setDelegationMode(principal.delegationMode());
			event.setToolName(toolName);
			event.setArgumentsJson(argumentsJson);
			event.setSuccess(success);
			event.setErrorMessage(error);
			event.setJti(principal.jti());
			mapper.insert(event);
		}
		catch (RuntimeException ex) {
			log.warn("tool audit insert failed tool={}: {}", toolName, ex.getMessage());
		}
	}
}
