package com.iam.integration;

import com.iam.domain.App;
import com.iam.domain.OrgUnit;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserAppAssignment;
import com.iam.domain.UserOrgMembership;
import com.iam.mapper.AppMapper;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InternalOrgQueryIT extends AbstractIntegrationTest {

	private static final String INTERNAL_KEY = "integration-internal-key";

	@Autowired
	private OrgUnitMapper orgUnitMapper;

	@Autowired
	private UserOrgMembershipMapper userOrgMembershipMapper;

	@Autowired
	private AppMapper appMapper;

	@Autowired
	private UserAppAssignmentMapper userAppAssignmentMapper;

	private final List<UUID> extraUserIds = new ArrayList<>();

	@AfterEach
	void cleanupExtraUsers() {
		for (UUID userId : extraUserIds) {
			jdbcTemplate.update("DELETE FROM user_app_assignments WHERE user_id = ?", userId);
			jdbcTemplate.update("DELETE FROM user_org_memberships WHERE user_id = ?", userId);
			jdbcTemplate.update("DELETE FROM tenant_memberships WHERE user_id = ?", userId);
			jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
		}
		extraUserIds.clear();
	}

	@Test
	void internalOrgEndpoints_requireValidApiKey() throws Exception {
		UUID tenantId = UUID.randomUUID();
		UUID orgUnitId = UUID.randomUUID();

		mockMvc.perform(get("/api/v1/internal/tenants/{tenantId}/org-units", tenantId))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value(40300));

		mockMvc.perform(get("/api/v1/internal/tenants/{tenantId}/org-units", tenantId)
						.header("X-Internal-Api-Key", "wrong-key"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value(40300));

		mockMvc.perform(orgUsers(tenantId, orgUnitId, false, 1, 200)
						.header("X-Internal-Api-Key", "wrong-key"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value(40300));
	}

	@Test
	void listOrgTree_returnsNestedActiveNodesAndPrunesDisabledSubtree() throws Exception {
		Fixture fx = runCommitted(this::seedFixture);

		mockMvc.perform(get("/api/v1/internal/tenants/{tenantId}/org-units", fx.tenantId)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data[0].id").value(fx.rootId.toString()))
				.andExpect(jsonPath("$.data[0].code").value("root"))
				.andExpect(jsonPath("$.data[0].name").value("Root"))
				.andExpect(jsonPath("$.data[0].status").value("ACTIVE"))
				.andExpect(jsonPath("$.data[0].children.length()").value(1))
				.andExpect(jsonPath("$.data[0].children[0].id").value(fx.salesId.toString()))
				.andExpect(jsonPath("$.data[0].children[0].children[0].id").value(fx.eastId.toString()))
				.andExpect(jsonPath("$.data[0].children[0].children[0].code").value("east"))
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.containsInRelativeOrder("root", "sales", "east")))
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem("disabled"))))
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem("hidden"))));
	}

	@Test
	void listOrgTree_disabledTenant_returnsForbidden() throws Exception {
		Fixture fx = runCommitted(this::seedFixture);
		runCommitted(() -> tenantMapper.updateStatus(fx.tenantId, "DISABLED"));

		mockMvc.perform(get("/api/v1/internal/tenants/{tenantId}/org-units", fx.tenantId)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value(40300))
				.andExpect(jsonPath("$.message").value("Tenant is disabled"));
	}

	@Test
	void listOrgTree_unknownTenant_returnsNotFound() throws Exception {
		mockMvc.perform(get("/api/v1/internal/tenants/{tenantId}/org-units", UUID.randomUUID())
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value(40400))
				.andExpect(jsonPath("$.message").value("Tenant not found"));
	}

	@Test
	void listOrgUsers_directAndIncludeSub_dedupesAndFiltersInactive() throws Exception {
		Fixture fx = runCommitted(this::seedFixture);

		mockMvc.perform(orgUsers(fx.tenantId, fx.salesId, false, 1, 200)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.size").value(200))
				.andExpect(jsonPath("$.data.total").value(2))
				.andExpect(jsonPath("$.data.items.length()").value(2))
				.andExpect(jsonPath("$.data.items[*].id").value(org.hamcrest.Matchers.containsInAnyOrder(
						fx.salesOnlyUserId.toString(), fx.multiDeptUserId.toString())));

		mockMvc.perform(orgUsers(fx.tenantId, fx.rootId, true, 1, 200)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.total").value(3))
				.andExpect(jsonPath("$.data.items.length()").value(3))
				.andExpect(jsonPath("$.data.items[*].id").value(org.hamcrest.Matchers.containsInAnyOrder(
						fx.salesOnlyUserId.toString(),
						fx.eastOnlyUserId.toString(),
						fx.multiDeptUserId.toString())))
				.andExpect(jsonPath("$.data.items[*].id").value(org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem(fx.disabledUserId.toString()))))
				.andExpect(jsonPath("$.data.items[*].id").value(org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem(fx.disabledMemberId.toString()))))
				.andExpect(jsonPath("$.data.items[*].id").value(org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem(fx.hiddenDeptUserId.toString()))));
	}

	@Test
	void listOrgUsers_pageAndSizeCap() throws Exception {
		Fixture fx = runCommitted(this::seedFixture);

		mockMvc.perform(orgUsers(fx.tenantId, fx.rootId, true, 1, 2)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.size").value(2))
				.andExpect(jsonPath("$.data.total").value(3))
				.andExpect(jsonPath("$.data.items.length()").value(2));

		mockMvc.perform(orgUsers(fx.tenantId, fx.rootId, true, 2, 2)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.page").value(2))
				.andExpect(jsonPath("$.data.size").value(2))
				.andExpect(jsonPath("$.data.total").value(3))
				.andExpect(jsonPath("$.data.items.length()").value(1));

		mockMvc.perform(orgUsers(fx.tenantId, fx.rootId, true, 1, 500)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.size").value(200))
				.andExpect(jsonPath("$.data.total").value(3))
				.andExpect(jsonPath("$.data.items.length()").value(3));
	}

	@Test
	void listOrgUsers_notFoundAndBadRequestAndDisabledTenant() throws Exception {
		Fixture fx = runCommitted(this::seedFixture);
		UUID foreignTenantId = runCommitted(() -> seedTenant(uniqueCode("it-tenant"), "Foreign").getId());
		UUID foreignOrgId = runCommitted(() -> insertOrg(foreignTenantId, null, "foreign", "Foreign", "/foreign", 0,
				"ACTIVE").getId());

		mockMvc.perform(orgUsers(fx.tenantId, UUID.randomUUID(), false, 1, 200)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value("Org unit not found"));

		mockMvc.perform(orgUsers(fx.tenantId, foreignOrgId, false, 1, 200)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value("Org unit not found"));

		mockMvc.perform(orgUsers(fx.tenantId, fx.disabledId, false, 1, 200)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value("Org unit not found"));

		mockMvc.perform(orgUsers(fx.tenantId, fx.hiddenId, true, 1, 200)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.message").value("Org unit not found"));

		mockMvc.perform(get("/api/v1/internal/users")
						.header("X-Internal-Api-Key", INTERNAL_KEY)
						.param("orgUnitId", fx.salesId.toString()))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value(40000))
				.andExpect(jsonPath("$.message").value("tenantId is required"));

		mockMvc.perform(get("/api/v1/internal/users")
						.header("X-Internal-Api-Key", INTERNAL_KEY)
						.param("tenantId", fx.tenantId.toString()))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value(40000))
				.andExpect(jsonPath("$.message").value("orgUnitId is required"));

		runCommitted(() -> tenantMapper.updateStatus(fx.tenantId, "DISABLED"));
		mockMvc.perform(orgUsers(fx.tenantId, fx.salesId, false, 1, 200)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.message").value("Tenant is disabled"));
	}

	@Test
	void listOrgTree_nonEmptyOnly_keepsEmptyByDefaultAndPrunesWhenRequested() throws Exception {
		NonEmptyFixture fx = runCommitted(this::seedNonEmptyFixture);

		mockMvc.perform(get("/api/v1/internal/tenants/{tenantId}/org-units", fx.tenantId)
						.param("nonEmptyOnly", "false")
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.hasItems(
						"root", "sales", "east", "vacant", "empty", "leaf", "ops")))
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem("hidden"))));

		mockMvc.perform(get("/api/v1/internal/tenants/{tenantId}/org-units", fx.tenantId)
						.param("nonEmptyOnly", "true")
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data[0].code").value("root"))
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.hasSize(4)))
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.containsInRelativeOrder(
						"root", "sales", "east")))
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.hasItem("ops")))
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem("vacant"))))
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem("empty"))))
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem("leaf"))))
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem("hidden"))));
	}

	@Test
	void listOrgTree_nonEmptyOnly_withAppCode_onlyKeepsDepartmentsWithAssignedUsers() throws Exception {
		NonEmptyFixture fx = runCommitted(this::seedNonEmptyFixture);

		mockMvc.perform(get("/api/v1/internal/tenants/{tenantId}/org-units", fx.tenantId)
						.param("nonEmptyOnly", "true")
						.param("appCode", "notes")
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.containsInRelativeOrder(
						"root", "sales", "east")))
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem("ops"))))
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.not(
						org.hamcrest.Matchers.hasItem("vacant"))));

		mockMvc.perform(get("/api/v1/internal/tenants/{tenantId}/org-units", fx.tenantId)
						.param("nonEmptyOnly", "true")
						.param("appCode", "  ")
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data..code").value(org.hamcrest.Matchers.hasItems("east", "ops")));
	}

	@Test
	void listOrgUsers_returnsEmailIncludingNull() throws Exception {
		NonEmptyFixture fx = runCommitted(this::seedNonEmptyFixture);

		mockMvc.perform(orgUsers(fx.tenantId, fx.eastId, false, 1, 200)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items.length()").value(1))
				.andExpect(jsonPath("$.data.items[0].id").value(fx.eastUserId.toString()))
				.andExpect(jsonPath("$.data.items[0].email").value(fx.eastUserEmail));

		mockMvc.perform(orgUsers(fx.tenantId, fx.opsId, false, 1, 200)
						.header("X-Internal-Api-Key", INTERNAL_KEY))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.items.length()").value(1))
				.andExpect(jsonPath("$.data.items[0].id").value(fx.opsUserId.toString()))
				.andExpect(jsonPath("$.data.items[0].email").value(org.hamcrest.Matchers.nullValue()));
	}

	private MockHttpServletRequestBuilder orgUsers(UUID tenantId, UUID orgUnitId, boolean includeSub,
			int page, int size) {
		return get("/api/v1/internal/users")
				.param("tenantId", tenantId.toString())
				.param("orgUnitId", orgUnitId.toString())
				.param("includeSubOrgUnits", Boolean.toString(includeSub))
				.param("page", Integer.toString(page))
				.param("size", Integer.toString(size));
	}

	private Fixture seedFixture() {
		Tenant tenant = seedTenant(uniqueCode("it-tenant"), "Internal Org Tenant");
		UUID tenantId = tenant.getId();
		OrgUnit root = insertOrg(tenantId, null, "root", "Root", "/root", 0, "ACTIVE");
		OrgUnit sales = insertOrg(tenantId, root.getId(), "sales", "Sales", "/root/sales", 1, "ACTIVE");
		OrgUnit east = insertOrg(tenantId, sales.getId(), "east", "East", "/root/sales/east", 2, "ACTIVE");
		OrgUnit disabled = insertOrg(tenantId, root.getId(), "disabled", "Disabled", "/root/disabled", 1, "DISABLED");
		OrgUnit hidden = insertOrg(tenantId, disabled.getId(), "hidden", "Hidden", "/root/disabled/hidden", 2, "ACTIVE");

		User salesOnly = addActiveMember(tenantId, sales.getId());
		User eastOnly = addActiveMember(tenantId, east.getId());
		User multi = addActiveMember(tenantId, sales.getId());
		addOrgMembership(tenantId, multi.getId(), east.getId());

		User disabledUser = addActiveMember(tenantId, sales.getId());
		userMapper.updateStatus(disabledUser.getId(), "DISABLED");

		User disabledMember = seedActiveUser(uniqueEmail());
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(tenantId);
		membership.setUserId(disabledMember.getId());
		membership.setIsPrimary(true);
		membership.setStatus("DISABLED");
		tenantMembershipMapper.insert(membership);
		addOrgMembership(tenantId, disabledMember.getId(), sales.getId());

		User hiddenDeptUser = addActiveMember(tenantId, hidden.getId());

		return new Fixture(tenantId, root.getId(), sales.getId(), east.getId(), disabled.getId(), hidden.getId(),
				salesOnly.getId(), eastOnly.getId(), multi.getId(), disabledUser.getId(), disabledMember.getId(),
				hiddenDeptUser.getId());
	}

	private User addActiveMember(UUID tenantId, UUID orgUnitId) {
		User user = seedActiveUser(uniqueEmail());
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(tenantId);
		membership.setUserId(user.getId());
		membership.setIsPrimary(true);
		membership.setStatus("ACTIVE");
		tenantMembershipMapper.insert(membership);
		addOrgMembership(tenantId, user.getId(), orgUnitId);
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
			String status) {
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
		orgUnitMapper.insert(orgUnit);
		return orgUnit;
	}

	private record Fixture(UUID tenantId, UUID rootId, UUID salesId, UUID eastId, UUID disabledId, UUID hiddenId,
			UUID salesOnlyUserId, UUID eastOnlyUserId, UUID multiDeptUserId, UUID disabledUserId,
			UUID disabledMemberId, UUID hiddenDeptUserId) {
	}

	/**
	 * 更完整的树：sales/east 有在职成员，vacant 与 empty/leaf 为空，
	 * ops 仅有已开通 desk 的无邮箱用户，hidden 在停用子树里也有在职成员。
	 * east 用户已开通 notes，ops 用户只开通 desk。
	 */
	private NonEmptyFixture seedNonEmptyFixture() {
		Tenant tenant = seedTenant(uniqueCode("it-tenant"), "NonEmpty Org Tenant");
		UUID tenantId = tenant.getId();
		OrgUnit root = insertOrg(tenantId, null, "root", "Root", "/root", 0, "ACTIVE");
		OrgUnit sales = insertOrg(tenantId, root.getId(), "sales", "Sales", "/root/sales", 1, "ACTIVE");
		OrgUnit east = insertOrg(tenantId, sales.getId(), "east", "East", "/root/sales/east", 2, "ACTIVE");
		OrgUnit vacant = insertOrg(tenantId, sales.getId(), "vacant", "Vacant", "/root/sales/vacant", 2, "ACTIVE");
		OrgUnit empty = insertOrg(tenantId, root.getId(), "empty", "Empty", "/root/empty", 1, "ACTIVE");
		OrgUnit leaf = insertOrg(tenantId, empty.getId(), "leaf", "Leaf", "/root/empty/leaf", 2, "ACTIVE");
		OrgUnit ops = insertOrg(tenantId, root.getId(), "ops", "Ops", "/root/ops", 1, "ACTIVE");
		OrgUnit disabled = insertOrg(tenantId, root.getId(), "disabled", "Disabled", "/root/disabled", 1, "DISABLED");
		OrgUnit hidden = insertOrg(tenantId, disabled.getId(), "hidden", "Hidden", "/root/disabled/hidden", 2, "ACTIVE");

		User salesUser = addActiveMember(tenantId, sales.getId());
		User eastUser = addActiveMember(tenantId, east.getId());
		User hiddenUser = addActiveMember(tenantId, hidden.getId());
		User disabledUser = addActiveMember(tenantId, sales.getId());
		userMapper.updateStatus(disabledUser.getId(), "DISABLED");

		User opsUser = addActiveMemberWithoutEmail(tenantId, ops.getId());

		App notes = seedApp(tenantId, "notes", "示例应用");
		App desk = seedApp(tenantId, "desk", "示例应用");
		assignApp(tenantId, eastUser.getId(), notes.getId());
		assignApp(tenantId, opsUser.getId(), desk.getId());

		return new NonEmptyFixture(tenantId, root.getId(), sales.getId(), east.getId(), vacant.getId(),
				empty.getId(), leaf.getId(), ops.getId(), hidden.getId(),
				salesUser.getId(), eastUser.getId(), eastUser.getEmail(), opsUser.getId(), hiddenUser.getId());
	}

	private User addActiveMemberWithoutEmail(UUID tenantId, UUID orgUnitId) {
		User user = new User();
		user.setId(UUID.randomUUID());
		user.setDisplayName("No Email User");
		user.setStatus("ACTIVE");
		userMapper.insert(user);
		extraUserIds.add(user.getId());
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(tenantId);
		membership.setUserId(user.getId());
		membership.setIsPrimary(true);
		membership.setStatus("ACTIVE");
		tenantMembershipMapper.insert(membership);
		addOrgMembership(tenantId, user.getId(), orgUnitId);
		return user;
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

	private void assignApp(UUID tenantId, UUID userId, UUID appId) {
		UserAppAssignment assignment = new UserAppAssignment();
		assignment.setTenantId(tenantId);
		assignment.setUserId(userId);
		assignment.setAppId(appId);
		userAppAssignmentMapper.insert(assignment);
	}

	private record NonEmptyFixture(UUID tenantId, UUID rootId, UUID salesId, UUID eastId, UUID vacantId,
			UUID emptyId, UUID leafId, UUID opsId, UUID hiddenId,
			UUID salesUserId, UUID eastUserId, String eastUserEmail, UUID opsUserId, UUID hiddenUserId) {
	}
}
