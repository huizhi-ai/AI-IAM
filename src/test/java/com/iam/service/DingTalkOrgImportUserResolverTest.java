package com.iam.service;

import com.iam.domain.DingTalkMirrorUser;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.dto.UserCreateRequest;
import com.iam.dto.UserResponse;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DingTalkOrgImportUserResolverTest {

	private static final UUID TENANT = UUID.randomUUID();

	private UserMapper userMapper;
	private FederatedIdentityMapper identityMapper;
	private TenantMembershipMapper tenantMembershipMapper;
	private UserAdminService userAdminService;
	private DingTalkOrgImportUserResolver resolver;

	@BeforeEach
	void setUp() {
		userMapper = mock(UserMapper.class);
		identityMapper = mock(FederatedIdentityMapper.class);
		tenantMembershipMapper = mock(TenantMembershipMapper.class);
		userAdminService = mock(UserAdminService.class);
		resolver = new DingTalkOrgImportUserResolver(userMapper, identityMapper, tenantMembershipMapper,
				userAdminService, mock(AdminAuditService.class));
		when(userMapper.findAllByEmailIgnoreCase(anyString())).thenReturn(List.of());
		when(identityMapper.findByUserId(any())).thenReturn(List.of());
	}

	private static DingTalkMirrorUser ding(String userid, String unionId, String email, String orgEmail) {
		DingTalkMirrorUser u = new DingTalkMirrorUser();
		u.setDingUserid(userid);
		u.setUnionId(unionId);
		u.setName("钉钉-" + userid);
		u.setEmail(email);
		u.setOrgEmail(orgEmail);
		u.setStatus("ACTIVE");
		return u;
	}

	private static User iam(String email) {
		User u = new User();
		u.setId(UUID.randomUUID());
		u.setEmail(email);
		u.setUsername(email);
		u.setDisplayName(email);
		u.setStatus("ACTIVE");
		return u;
	}

	private void inTenant(User u) {
		TenantMembership tm = new TenantMembership();
		tm.setTenantId(TENANT);
		tm.setUserId(u.getId());
		tm.setStatus("ACTIVE");
		when(tenantMembershipMapper.findByTenantIdAndUserId(TENANT, u.getId())).thenReturn(tm);
	}

	@Test
	void linksByUnionIdFirst() {
		User u = iam("a@x.com");
		inTenant(u);
		FederatedIdentity fi = new FederatedIdentity();
		fi.setUserId(u.getId());
		fi.setProvider("DINGTALK");
		when(identityMapper.findByProviderAndSubject("DINGTALK", "union-a")).thenReturn(fi);
		when(userMapper.findById(u.getId())).thenReturn(u);

		DingTalkOrgImportUserResolver.Outcome out = resolver.resolve(TENANT, "demo", ding("a", "union-a", null, null), null);

		assertThat(out.action()).isEqualTo("LINKED");
		assertThat(out.userId()).isEqualTo(u.getId());
		verify(userAdminService, never()).create(any());
		verify(tenantMembershipMapper, never()).insert(any());
	}

	@Test
	void linksByOrgEmailAndAddsTenantMembershipAndBindsIdentity() {
		User u = iam("b@corp.com");
		when(userMapper.findAllByEmailIgnoreCase("b@corp.com")).thenReturn(List.of(u));

		DingTalkOrgImportUserResolver.Outcome out = resolver.resolve(TENANT, "demo",
				ding("b", "union-b", null, "B@Corp.com"), null);

		assertThat(out.action()).isEqualTo("LINKED");
		verify(tenantMembershipMapper).insert(any());
		ArgumentCaptor<FederatedIdentity> fi = ArgumentCaptor.forClass(FederatedIdentity.class);
		verify(identityMapper).insert(fi.capture());
		assertThat(fi.getValue().getSubject()).isEqualTo("union-b");
		assertThat(fi.getValue().getUserId()).isEqualTo(u.getId());
	}

	@Test
	void skipsAmbiguousEmailAndDisabledUsers() {
		when(userMapper.findAllByEmailIgnoreCase("dup@x.com")).thenReturn(List.of(iam("dup@x.com"), iam("DUP@x.com")));
		assertThat(resolver.resolve(TENANT, "demo", ding("d", null, "dup@x.com", null), "pw-123456").reason())
				.contains("多个 IAM 用户");

		User disabled = iam("off@x.com");
		disabled.setStatus("DISABLED");
		when(userMapper.findAllByEmailIgnoreCase("off@x.com")).thenReturn(List.of(disabled));
		assertThat(resolver.resolve(TENANT, "demo", ding("o", null, "off@x.com", null), null).skipped()).isTrue();
		verify(userAdminService, never()).create(any());
	}

	@Test
	void createsMissingUserWithInitialPasswordAndNoRoles() {
		UserResponse created = new UserResponse();
		created.setId(UUID.randomUUID());
		when(userAdminService.create(any())).thenReturn(created);

		DingTalkOrgImportUserResolver.Outcome out = resolver.resolve(TENANT, "demo",
				ding("n", "union-n", "New@x.com", null), "Init-Pass-1");

		assertThat(out.action()).isEqualTo("CREATED");
		ArgumentCaptor<UserCreateRequest> req = ArgumentCaptor.forClass(UserCreateRequest.class);
		verify(userAdminService).create(req.capture());
		assertThat(req.getValue().getEmail()).isEqualTo("new@x.com");
		assertThat(req.getValue().getTenantId()).isEqualTo(TENANT);
		assertThat(req.getValue().getRoleCodes()).isNull();
		assertThat(req.getValue().getInitialPassword()).isEqualTo("Init-Pass-1");
		verify(identityMapper).insert(any());
	}

	@Test
	void doesNotCreateWithoutPasswordOrEmail() {
		assertThat(resolver.resolve(TENANT, "demo", ding("p", null, "p@x.com", null), null).reason())
				.contains("初始密码");
		assertThat(resolver.resolve(TENANT, "demo", ding("q", null, null, null), "pw-123456").reason())
				.contains("没有邮箱");
		verify(userAdminService, never()).create(any());
	}

	@Test
	void doesNotStealUnionIdBoundToAnotherUser() {
		User u = iam("c@x.com");
		inTenant(u);
		when(userMapper.findAllByEmailIgnoreCase("c@x.com")).thenReturn(List.of(u));
		FederatedIdentity other = new FederatedIdentity();
		other.setUserId(UUID.randomUUID());
		// 第一次（匹配阶段）按 unionId 找到的身份指向不存在的用户 → 回落邮箱；绑定阶段发现被占用 → 不改
		when(identityMapper.findByProviderAndSubject(eq("DINGTALK"), eq("union-c"))).thenReturn(other);
		when(userMapper.findById(other.getUserId())).thenReturn(null);

		DingTalkOrgImportUserResolver.Outcome out = resolver.resolve(TENANT, "demo", ding("c", "union-c", "c@x.com", null), null);

		assertThat(out.userId()).isEqualTo(u.getId());
		verify(identityMapper, never()).insert(any());
	}

	@Test
	void neverLinksSystemAccount_byEmailOrUnionId() {
		User system = iam("robot@x.com");
		system.setUserType(com.iam.domain.UserTypes.SYSTEM);
		when(userMapper.findAllByEmailIgnoreCase("robot@x.com")).thenReturn(List.of(system));

		DingTalkOrgImportUserResolver.Outcome byEmail = resolver.resolve(TENANT, "demo",
				ding("r", "union-r", "robot@x.com", null), "Fake-Test-Pass-0000");

		assertThat(byEmail.skipped()).isTrue();
		assertThat(byEmail.reason()).contains("系统账号");

		FederatedIdentity fi = new FederatedIdentity();
		fi.setUserId(system.getId());
		fi.setProvider("DINGTALK");
		when(identityMapper.findByProviderAndSubject("DINGTALK", "union-s")).thenReturn(fi);
		when(userMapper.findById(system.getId())).thenReturn(system);
		assertThat(resolver.resolve(TENANT, "demo", ding("s", "union-s", null, null), null).skipped()).isTrue();

		verify(tenantMembershipMapper, never()).insert(any());
		verify(identityMapper, never()).insert(any());
		verify(userAdminService, never()).create(any());
	}
}
