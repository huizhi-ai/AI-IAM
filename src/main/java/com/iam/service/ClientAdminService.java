package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.App;
import com.iam.domain.Client;
import com.iam.domain.ClientRedirectUri;
import com.iam.domain.ClientScope;
import com.iam.domain.Permission;
import com.iam.dto.ClientCreateRequest;
import com.iam.dto.ClientResponse;
import com.iam.dto.ClientUpdateRequest;
import com.iam.mapper.AppMapper;
import com.iam.mapper.ClientMapper;
import com.iam.mapper.ClientRedirectUriMapper;
import com.iam.mapper.ClientScopeMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.security.PlatformAdminAuthorization;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ClientAdminService {

	private final ClientMapper clientMapper;
	private final ClientRedirectUriMapper redirectUriMapper;
	private final ClientScopeMapper clientScopeMapper;
	private final PermissionMapper permissionMapper;
	private final AppMapper appMapper;
	private final AppAdminService appAdminService;
	private final TenantService tenantService;
	private final PlatformAdminAuthorization authorization;
	private final PasswordEncoder passwordEncoder;
	private final AdminAuditService adminAuditService;

	public List<ClientResponse> list(UUID tenantId) {
		authorization.requireTenantAccess(tenantId);
		tenantService.requireTenant(tenantId);
		return clientMapper.findByTenantId(tenantId).stream()
				.map(this::toResponse)
				.collect(Collectors.toList());
	}

	@Transactional
	public ClientResponse create(UUID tenantId, ClientCreateRequest request) {
		authorization.requireTenantAccess(tenantId);
		tenantService.requireTenant(tenantId);
		if (clientMapper.findByTenantIdAndClientId(tenantId, request.getClientId().trim()) != null) {
			throw BusinessException.badRequest("clientId already exists");
		}
		App app = appAdminService.requireAppInTenant(request.getAppId(), tenantId);
		Client client = new Client();
		client.setId(UUID.randomUUID());
		client.setTenantId(tenantId);
		client.setAppId(app.getId());
		client.setClientId(request.getClientId().trim());
		client.setClientType(request.getClientType());
		client.setName(request.getName().trim());
		client.setDescription(request.getDescription());
		client.setGrantTypes(request.getGrantTypes());
		client.setRequirePkce(request.getRequirePkce() != null && request.getRequirePkce());
		client.setEnabled(request.getEnabled() == null || request.getEnabled());
		if (StringUtils.hasText(request.getClientSecret())) {
			client.setClientSecretHash(passwordEncoder.encode(request.getClientSecret()));
		}
		clientMapper.insert(client);
		replaceRedirectUris(client.getId(), request.getRedirectUris());
		replaceScopes(client.getId(), request.getScopeCodes());
		Client created = clientMapper.findById(client.getId());
		adminAuditService.record("clients", created.getId(), AdminAuditService.CREATE, null, clientSnapshot(created));
		return toResponse(created);
	}

	@Transactional
	public ClientResponse update(UUID tenantId, UUID id, ClientUpdateRequest request) {
		authorization.requireTenantAccess(tenantId);
		Client client = requireClientInTenant(id, tenantId);
		Map<String, Object> before = clientSnapshot(client);
		if (StringUtils.hasText(request.getClientType())) {
			client.setClientType(request.getClientType());
		}
		if (StringUtils.hasText(request.getName())) {
			client.setName(request.getName().trim());
		}
		if (request.getDescription() != null) {
			client.setDescription(request.getDescription());
		}
		if (StringUtils.hasText(request.getGrantTypes())) {
			client.setGrantTypes(request.getGrantTypes());
		}
		if (request.getRequirePkce() != null) {
			client.setRequirePkce(request.getRequirePkce());
		}
		if (request.getEnabled() != null) {
			client.setEnabled(request.getEnabled());
		}
		if (StringUtils.hasText(request.getClientSecret())) {
			client.setClientSecretHash(passwordEncoder.encode(request.getClientSecret()));
		}
		clientMapper.update(client);
		if (request.getRedirectUris() != null) {
			replaceRedirectUris(id, request.getRedirectUris());
		}
		if (request.getScopeCodes() != null) {
			replaceScopes(id, request.getScopeCodes());
		}
		Client updated = clientMapper.findById(id);
		adminAuditService.record("clients", id, AdminAuditService.UPDATE, before, clientSnapshot(updated));
		return toResponse(updated);
	}

	private void replaceRedirectUris(UUID clientId, List<String> redirectUris) {
		redirectUriMapper.deleteByClientId(clientId);
		if (redirectUris == null) {
			return;
		}
		for (String uri : redirectUris) {
			if (!StringUtils.hasText(uri)) {
				continue;
			}
			ClientRedirectUri row = new ClientRedirectUri();
			row.setId(UUID.randomUUID());
			row.setClientId(clientId);
			row.setRedirectUri(uri.trim());
			redirectUriMapper.insert(row);
		}
	}

	private void replaceScopes(UUID clientId, List<String> scopeCodes) {
		clientScopeMapper.deleteByClientId(clientId);
		if (scopeCodes == null) {
			return;
		}
		for (String code : scopeCodes) {
			Permission permission = permissionMapper.findByCode(code);
			if (permission == null) {
				throw BusinessException.notFound("Permission/scope not found: " + code);
			}
			ClientScope scope = new ClientScope();
			scope.setClientId(clientId);
			scope.setPermissionId(permission.getId());
			clientScopeMapper.insert(scope);
		}
	}

	private Map<String, Object> clientSnapshot(Client client) {
		return AdminAuditService.snapshot(
				"id", client.getId(),
				"tenantId", client.getTenantId(),
				"appId", client.getAppId(),
				"clientId", client.getClientId(),
				"name", client.getName(),
				"enabled", client.getEnabled());
	}

	private Client requireClientInTenant(UUID id, UUID tenantId) {
		Client client = clientMapper.findById(id);
		if (client == null || !tenantId.equals(client.getTenantId())) {
			throw BusinessException.notFound("Client not found");
		}
		return client;
	}

	private ClientResponse toResponse(Client client) {
		ClientResponse response = new ClientResponse();
		response.setId(client.getId());
		response.setTenantId(client.getTenantId());
		response.setAppId(client.getAppId());
		if (client.getAppId() != null) {
			App app = appMapper.findById(client.getAppId());
			if (app != null) {
				response.setAppCode(app.getCode());
			}
		}
		response.setClientId(client.getClientId());
		response.setClientType(client.getClientType());
		response.setName(client.getName());
		response.setDescription(client.getDescription());
		response.setGrantTypes(client.getGrantTypes());
		response.setRequirePkce(client.getRequirePkce());
		response.setEnabled(client.getEnabled());
		response.setRedirectUris(redirectUriMapper.findByClientId(client.getId()).stream()
				.map(ClientRedirectUri::getRedirectUri)
				.collect(Collectors.toList()));
		response.setScopeCodes(permissionMapper.findByClientId(client.getId()).stream()
				.map(Permission::getCode)
				.collect(Collectors.toList()));
		response.setCreatedAt(client.getCreatedAt());
		response.setUpdatedAt(client.getUpdatedAt());
		return response;
	}
}
