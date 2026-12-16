package com.iam.service;

import com.iam.client.DingTalkClient;
import com.iam.common.BusinessException;
import com.iam.common.EmailNormalizer;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.User;
import com.iam.dto.DingTalkIdentityBindingRequest;
import com.iam.dto.DingTalkIdentityBindingResponse;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.UserMapper;
import com.iam.security.PlatformAdminAuthorization;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DingTalkIdentityBindingService {

	private final FederatedIdentityMapper federatedIdentityMapper;
	private final UserMapper userMapper;
	private final PlatformAdminAuthorization authorization;
	private final AdminAuditService adminAuditService;
	private final PrivilegedAccountGuard privilegedAccountGuard;

	@Transactional
	public DingTalkIdentityBindingResponse bind(UUID userId, DingTalkIdentityBindingRequest request) {
		authorization.requirePlatformAdmin();
		User user = userMapper.findById(userId);
		if (user == null) {
			throw BusinessException.notFound("用户不存在");
		}
		privilegedAccountGuard.checkExternalIdentityBinding(user, "钉钉");
		String subject = request.getSubject().trim();
		FederatedIdentity occupied = federatedIdentityMapper.findByProviderAndSubject(
				DingTalkClient.PROVIDER, subject);
		if (occupied != null && !userId.equals(occupied.getUserId())) {
			throw BusinessException.badRequest("该钉钉身份已绑定其他用户");
		}
		if (occupied == null) {
			federatedIdentityMapper.deleteByUserIdAndProvider(userId, DingTalkClient.PROVIDER);
			FederatedIdentity identity = new FederatedIdentity();
			identity.setId(UUID.randomUUID());
			identity.setUserId(userId);
			identity.setProvider(DingTalkClient.PROVIDER);
			identity.setSubject(subject);
			identity.setEmail(EmailNormalizer.normalize(request.getEmail()));
			identity.setProfileSnapshot("{}");
			identity.setCreatedAt(OffsetDateTime.now());
			identity.setUpdatedAt(OffsetDateTime.now());
			federatedIdentityMapper.insert(identity);
			adminAuditService.record("federated_identities", identity.getId(), AdminAuditService.CREATE, null,
					snapshot(identity));
			occupied = identity;
		}
		return toResponse(occupied);
	}

	public DingTalkIdentityBindingResponse get(UUID userId) {
		authorization.requirePlatformAdmin();
		return federatedIdentityMapper.findByUserId(userId).stream()
				.filter(item -> DingTalkClient.PROVIDER.equals(item.getProvider()))
				.findFirst()
				.map(DingTalkIdentityBindingService::toResponse)
				.orElse(null);
	}

	public void unbind(UUID userId) {
		authorization.requirePlatformAdmin();
		FederatedIdentity existing = federatedIdentityMapper.findByUserId(userId).stream()
				.filter(item -> DingTalkClient.PROVIDER.equals(item.getProvider()))
				.findFirst()
				.orElse(null);
		federatedIdentityMapper.deleteByUserIdAndProvider(userId, DingTalkClient.PROVIDER);
		if (existing != null) {
			adminAuditService.record("federated_identities", existing.getId(), AdminAuditService.DELETE,
					snapshot(existing), null);
		}
	}

	private static java.util.Map<String, Object> snapshot(FederatedIdentity identity) {
		return AdminAuditService.snapshot(
				"userId", identity.getUserId(),
				"provider", identity.getProvider(),
				"subject", identity.getSubject(),
				"email", identity.getEmail());
	}

	private static DingTalkIdentityBindingResponse toResponse(FederatedIdentity identity) {
		return new DingTalkIdentityBindingResponse(
				identity.getUserId(), identity.getProvider(), identity.getSubject(), identity.getEmail());
	}
}
