package com.iam.support;

import com.iam.domain.Credential;
import com.iam.domain.OrgUnit;
import com.iam.domain.Permission;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;

import java.time.OffsetDateTime;
import java.util.UUID;

public final class TestFixtures {

	public static final UUID USER_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
	public static final UUID TENANT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
	public static final UUID ROLE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
	public static final String EMAIL = "user@example.com";
	public static final String PASSWORD = "password123";

	private TestFixtures() {
	}

	public static User activeUser() {
		User user = new User();
		user.setId(USER_ID);
		user.setEmail(EMAIL);
		user.setUsername("testuser");
		user.setDisplayName("Test User");
		user.setStatus("ACTIVE");
		user.setCreatedAt(OffsetDateTime.now());
		user.setUpdatedAt(OffsetDateTime.now());
		return user;
	}

	public static Credential passwordCredential(String hash) {
		Credential credential = new Credential();
		credential.setId(UUID.randomUUID());
		credential.setUserId(USER_ID);
		credential.setType("PASSWORD");
		credential.setSecretHash(hash);
		return credential;
	}

	public static Tenant tenant() {
		Tenant tenant = new Tenant();
		tenant.setId(TENANT_ID);
		tenant.setCode("acme");
		tenant.setName("Acme");
		tenant.setStatus("ACTIVE");
		return tenant;
	}

	public static Role tenantAdminRole() {
		Role role = new Role();
		role.setId(ROLE_ID);
		role.setTenantId(TENANT_ID);
		role.setCode("tenant.admin");
		role.setName("Tenant Admin");
		role.setDataScope("TENANT");
		return role;
	}

	public static TenantMembership membership(UUID tenantId, UUID userId) {
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(tenantId);
		membership.setUserId(userId);
		membership.setIsPrimary(true);
		membership.setStatus("ACTIVE");
		return membership;
	}

	public static Permission permission(String code) {
		Permission permission = new Permission();
		permission.setId(UUID.randomUUID());
		permission.setCode(code);
		permission.setName(code);
		permission.setKind("API");
		return permission;
	}

	public static OrgUnit orgUnit(UUID id, UUID tenantId, String code, UUID parentId, int depth, String path) {
		OrgUnit orgUnit = new OrgUnit();
		orgUnit.setId(id);
		orgUnit.setTenantId(tenantId);
		orgUnit.setParentId(parentId);
		orgUnit.setCode(code);
		orgUnit.setName(code);
		orgUnit.setDepth(depth);
		orgUnit.setPath(path);
		orgUnit.setSortOrder(0);
		orgUnit.setStatus("ACTIVE");
		return orgUnit;
	}
}
