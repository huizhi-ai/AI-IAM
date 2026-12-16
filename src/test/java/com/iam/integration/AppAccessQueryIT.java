package com.iam.integration;

import com.iam.domain.App;
import com.iam.domain.OrgUnit;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserAppAssignment;
import com.iam.domain.UserOrgMembership;
import com.iam.domain.UserRole;
import com.iam.mapper.AppMapper;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AppAccessQueryIT extends AbstractIntegrationTest {

	private static final String INTERNAL_KEY = "integration-internal-key";

	@Autowired
	private OrgUnitMapper orgUnitMapper;

	@Autowired
	private UserOrgMembershipMapper userOrgMembershipMapper;

	@Autowired
	private AppMapper appMapper;

	@Autowired
	private UserAppAssignmentMapper userAppAssignmentMapper;

	@Test
	void visibleUsers_deptAndChildren_returnsFullyActiveOrgUnitIds_andExcludesDisabledParentSubtree()
			throws Exception {
		Fixture fx = runCommitted(this::seedFixture);

		mockMvc.perform(visibleUsers(fx.tenantId, fx.salesLeadId)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data.allUsers").value(false))
				.andExpect(jsonPath("$.data.dataScope").value("DEPT_AND_CHILDREN"))
				.andExpect(jsonPath("$.data.userIds.length()").value(4))
				.andExpect(jsonPath("$.data.userIds").value(containsInAnyOrder(
						fx.salesLeadId.toString(), fx.eastMemberId.toString(), fx.multiDeptUserId.toString(),
						fx.tenantAdminId.toString())))
				.andExpect(jsonPath("$.data.userIds").value(not(hasItem(fx.hiddenMemberId.toString()))))
				.andExpect(jsonPath("$.data.orgUnitIds").value(contains(
						fx.salesId.toString(), fx.eastId.toString())))
				.andExpect(jsonPath("$.data.orgUnitIds").value(not(hasItem(fx.hiddenId.toString()))))
				.andExpect(jsonPath("$.data.orgUnitIds").value(not(hasItem(fx.disabledId.toString()))));
	}

	@Test
	void visibleUsers_hiddenOperator_doesNotSeeDisabledParentSubtree_andOrgUnitIdsEmpty() throws Exception {
		Fixture fx = runCommitted(this::seedFixture);

		mockMvc.perform(visibleUsers(fx.tenantId, fx.hiddenLeadId)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.allUsers").value(false))
				.andExpect(jsonPath("$.data.dataScope").value("DEPT_AND_CHILDREN"))
				.andExpect(jsonPath("$.data.userIds").value(contains(fx.hiddenLeadId.toString())))
				.andExpect(jsonPath("$.data.userIds").value(not(hasItem(fx.hiddenMemberId.toString()))))
				.andExpect(jsonPath("$.data.orgUnitIds").isArray())
				.andExpect(jsonPath("$.data.orgUnitIds.length()").value(0));
	}

	@Test
	void visibleUsers_subordinates_ignoresLedOrgUnderDisabledParent() throws Exception {
		Fixture fx = runCommitted(this::seedFixture);

		mockMvc.perform(visibleUsers(fx.tenantId, fx.hiddenLeaderUserId)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.dataScope").value("SUBORDINATES"))
				.andExpect(jsonPath("$.data.userIds").value(contains(fx.hiddenLeaderUserId.toString())))
				.andExpect(jsonPath("$.data.userIds").value(not(hasItem(fx.hiddenMemberId.toString()))))
				.andExpect(jsonPath("$.data.userIds").value(not(hasItem(fx.hiddenLeadId.toString()))))
				.andExpect(jsonPath("$.data.orgUnitIds.length()").value(0));
	}

	@Test
	void visibleUsers_tenantScope_returnsAllUsersAndEmptyOrgUnitIds() throws Exception {
		Fixture fx = runCommitted(this::seedFixture);

		mockMvc.perform(visibleUsers(fx.tenantId, fx.tenantAdminId)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.allUsers").value(true))
				.andExpect(jsonPath("$.data.dataScope").value("TENANT"))
				.andExpect(jsonPath("$.data.userIds").isArray())
				.andExpect(jsonPath("$.data.userIds.length()").value(0))
				.andExpect(jsonPath("$.data.orgUnitIds").isArray())
				.andExpect(jsonPath("$.data.orgUnitIds.length()").value(0));
	}

	private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder visibleUsers(
			UUID tenantId, UUID userId) {
		return get("/api/v1/internal/apps/{appCode}/users/{userId}/visible-users", "notes", userId)
				.param("tenantId", tenantId.toString());
	}

	private Fixture seedFixture() {
		Tenant tenant = seedTenant(uniqueCode("it-tenant"), "App Access Org Tenant");
		UUID tenantId = tenant.getId();
		App notes = seedApp(tenantId, "notes", "示例应用");

		OrgUnit root = insertOrg(tenantId, null, "root", "Root", "/root", 0, "ACTIVE", null);
		OrgUnit sales = insertOrg(tenantId, root.getId(), "sales", "Sales", "/root/sales", 1, "ACTIVE", null);
		OrgUnit east = insertOrg(tenantId, sales.getId(), "east", "East", "/root/sales/east", 2, "ACTIVE", null);
		OrgUnit disabled = insertOrg(tenantId, root.getId(), "disabled", "Disabled", "/root/disabled", 1, "DISABLED",
				null);
		OrgUnit hidden = insertOrg(tenantId, disabled.getId(), "hidden", "Hidden", "/root/disabled/hidden", 2, "ACTIVE",
				null);

		Role deptTreeRole = insertAppRole(tenantId, notes.getId(), uniqueCode("it-dept-tree"), "DEPT_AND_CHILDREN");
		Role tenantRole = insertAppRole(tenantId, notes.getId(), uniqueCode("it-tenant"), "TENANT");
		Role subordinatesRole = insertAppRole(tenantId, notes.getId(), uniqueCode("it-subordinates"), "SUBORDINATES");

		User salesLead = addAssignedMember(tenantId, notes.getId(), sales.getId(), deptTreeRole.getId());
		User eastMember = addAssignedMember(tenantId, notes.getId(), east.getId(), deptTreeRole.getId());
		User multi = addAssignedMember(tenantId, notes.getId(), sales.getId(), deptTreeRole.getId());
		addOrgMembership(tenantId, multi.getId(), hidden.getId());
		User hiddenMember = addAssignedMember(tenantId, notes.getId(), hidden.getId(), deptTreeRole.getId());
		User hiddenLead = addAssignedMember(tenantId, notes.getId(), hidden.getId(), deptTreeRole.getId());
		User tenantAdmin = addAssignedMember(tenantId, notes.getId(), sales.getId(), tenantRole.getId());
		User hiddenLeaderUser = addAssignedMember(tenantId, notes.getId(), hidden.getId(), subordinatesRole.getId());
		hidden.setLeaderUserId(hiddenLeaderUser.getId());
		orgUnitMapper.update(hidden);

		return new Fixture(tenantId, sales.getId(), east.getId(), disabled.getId(), hidden.getId(),
				salesLead.getId(), eastMember.getId(), multi.getId(), hiddenMember.getId(), hiddenLead.getId(),
				tenantAdmin.getId(), hiddenLeaderUser.getId());
	}

	private User addAssignedMember(UUID tenantId, UUID appId, UUID orgUnitId, UUID roleId) {
		User user = seedActiveUser(uniqueEmail());
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(tenantId);
		membership.setUserId(user.getId());
		membership.setIsPrimary(true);
		membership.setStatus("ACTIVE");
		tenantMembershipMapper.insert(membership);
		addOrgMembership(tenantId, user.getId(), orgUnitId);
		UserAppAssignment assignment = new UserAppAssignment();
		assignment.setTenantId(tenantId);
		assignment.setUserId(user.getId());
		assignment.setAppId(appId);
		userAppAssignmentMapper.insert(assignment);
		UserRole userRole = new UserRole();
		userRole.setTenantId(tenantId);
		userRole.setUserId(user.getId());
		userRole.setRoleId(roleId);
		userRoleMapper.insert(userRole);
		return user;
	}

	private void addOrgMembership(UUID tenantId, UUID userId, UUID orgUnitId) {
		UserOrgMembership membership = new UserOrgMembership();
		membership.setTenantId(tenantId);
		membership.setUserId(userId);
		membership.setOrgUnitId(orgUnitId);
		membership.setIsPrimary(false);
		userOrgMembershipMapper.insert(membership);
	}

	private OrgUnit insertOrg(UUID tenantId, UUID parentId, String code, String name, String path, int depth,
			String status, UUID leaderUserId) {
		OrgUnit orgUnit = new OrgUnit();
		orgUnit.setId(UUID.randomUUID());
		orgUnit.setTenantId(tenantId);
		orgUnit.setParentId(parentId);
		orgUnit.setCode(code);
		orgUnit.setName(name);
		orgUnit.setPath(path);
		orgUnit.setDepth(depth);
		orgUnit.setSortOrder(0);
		orgUnit.setStatus(status);
		orgUnit.setLeaderUserId(leaderUserId);
		orgUnitMapper.insert(orgUnit);
		return orgUnit;
	}

	private App seedApp(UUID tenantId, String code, String name) {
		App app = new App();
		app.setId(UUID.randomUUID());
		app.setTenantId(tenantId);
		app.setCode(code);
		app.setName(name);
		app.setSortOrder(0);
		app.setEnabled(true);
		appMapper.insert(app);
		return app;
	}

	private Role insertAppRole(UUID tenantId, UUID appId, String code, String dataScope) {
		Role role = new Role();
		role.setId(UUID.randomUUID());
		role.setTenantId(tenantId);
		role.setAppId(appId);
		role.setCode(code);
		role.setName(code);
		role.setDataScope(dataScope);
		roleMapper.insert(role);
		return role;
	}

	private record Fixture(UUID tenantId, UUID salesId, UUID eastId, UUID disabledId, UUID hiddenId,
			UUID salesLeadId, UUID eastMemberId, UUID multiDeptUserId, UUID hiddenMemberId, UUID hiddenLeadId,
			UUID tenantAdminId, UUID hiddenLeaderUserId) {
	}
}
