package com.iam.service;

import com.iam.client.DingTalkClient;
import com.iam.common.BusinessException;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.User;
import com.iam.dto.DingTalkIdentityBindingRequest;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.UserMapper;
import com.iam.security.PlatformAdminAuthorization;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DingTalkIdentityBindingServiceTest {

	@Mock private FederatedIdentityMapper federatedIdentityMapper;
	@Mock private UserMapper userMapper;
	@Mock private PlatformAdminAuthorization authorization;
	@Mock private AdminAuditService adminAuditService;
	@Mock private PrivilegedAccountGuard privilegedAccountGuard;
	@InjectMocks private DingTalkIdentityBindingService service;

	@Test
	void bindsSubjectToExistingUser() {
		UUID userId = UUID.randomUUID();
		User user = new User();
		user.setId(userId);
		when(userMapper.findById(userId)).thenReturn(user);
		DingTalkIdentityBindingRequest request = new DingTalkIdentityBindingRequest();
		request.setSubject(" union-id ");
		request.setEmail("  User@Example.COM ");

		service.bind(userId, request);

		verify(federatedIdentityMapper).deleteByUserIdAndProvider(userId, DingTalkClient.PROVIDER);
		ArgumentCaptor<FederatedIdentity> captor = ArgumentCaptor.forClass(FederatedIdentity.class);
		verify(federatedIdentityMapper).insert(captor.capture());
		assertEquals("union-id", captor.getValue().getSubject());
		assertEquals(userId, captor.getValue().getUserId());
		assertEquals("user@example.com", captor.getValue().getEmail());
	}

	@Test
	void rejectsSubjectAlreadyBoundToAnotherUser() {
		UUID userId = UUID.randomUUID();
		User user = new User();
		user.setId(userId);
		when(userMapper.findById(userId)).thenReturn(user);
		FederatedIdentity occupied = new FederatedIdentity();
		occupied.setUserId(UUID.randomUUID());
		when(federatedIdentityMapper.findByProviderAndSubject(DingTalkClient.PROVIDER, "union-id"))
				.thenReturn(occupied);
		DingTalkIdentityBindingRequest request = new DingTalkIdentityBindingRequest();
		request.setSubject("union-id");

		assertThrows(BusinessException.class, () -> service.bind(userId, request));
	}

	@Test
	void bindingSystemAccount_isRefusedByGuardBeforeAnyWrite() {
		java.util.UUID userId = java.util.UUID.randomUUID();
		com.iam.domain.User user = new com.iam.domain.User();
		user.setId(userId);
		user.setUserType(com.iam.domain.UserTypes.SYSTEM);
		org.mockito.Mockito.when(userMapper.findById(userId)).thenReturn(user);
		org.mockito.Mockito.doThrow(new com.iam.common.BusinessException(
						com.iam.common.ErrorCodes.SYSTEM_ACCOUNT_PROTECTED, "系统账号不能绑定钉钉"))
				.when(privilegedAccountGuard).checkExternalIdentityBinding(user, "钉钉");
		com.iam.dto.DingTalkIdentityBindingRequest request = new com.iam.dto.DingTalkIdentityBindingRequest();
		request.setSubject("union-x");

		org.junit.jupiter.api.Assertions.assertThrows(com.iam.common.BusinessException.class,
				() -> service.bind(userId, request));
		org.mockito.Mockito.verify(federatedIdentityMapper, org.mockito.Mockito.never()).insert(org.mockito.ArgumentMatchers.any());
		org.mockito.Mockito.verify(federatedIdentityMapper, org.mockito.Mockito.never())
				.deleteByUserIdAndProvider(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
	}
}
