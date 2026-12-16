package com.iam.integration;

import com.iam.domain.Tenant;
import com.iam.domain.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 测试用物理删除用户（IAM_USER_HARD_DELETE_ENABLED=true）。 */
@TestPropertySource(properties = "iam.user-hard-delete-enabled=true")
class UserHardDeleteIT extends AbstractIntegrationTest {

	private final List<UUID> deletedIds = new ArrayList<>();

	@AfterEach
	void cleanupDeletedUserAudit() {
		for (UUID id : deletedIds) {
			jdbcTemplate.update("DELETE FROM admin_audit_logs WHERE target_table_id = ?", id.toString());
			jdbcTemplate.update("DELETE FROM audit_events WHERE detail::text LIKE ?", "%" + id + "%");
		}
	}

	@Test
	void platformAdmin_deletesUserAndAllIamRecords_keepsAuditWithNullUser() throws Exception {
		String token = runCommitted(this::platformAdminToken);
		Tenant tenant = runCommitted(() -> seedTenant(uniqueCode("it-tenant"), "Delete Tenant"));
		User target = runCommitted(() -> seedTenantAdmin(tenant.getId()));
		UUID id = target.getId();
		deletedIds.add(id);
		runCommitted(() -> {
			jdbcTemplate.update("INSERT INTO credentials (user_id, type, secret_hash) VALUES (?, 'PASSWORD', 'x')", id);
			jdbcTemplate.update("""
					INSERT INTO federated_identities (user_id, provider, subject, email)
					VALUES (?, 'FXIAOKE', ?, ?)
					""", id, "it-fx-" + id, target.getEmail());
			jdbcTemplate.update("""
					INSERT INTO user_external_ids (user_id, tenant_id, system, external_id)
					VALUES (?, ?, 'notes', ?)
					""", id, tenant.getId(), "it-notes-" + id);
			jdbcTemplate.update("""
					INSERT INTO refresh_tokens (tenant_id, user_id, token_hash, expires_at)
					VALUES (?, ?, ?, NOW() + INTERVAL '1 day')
					""", tenant.getId(), id, "it-hash-" + id);
			jdbcTemplate.update("""
					INSERT INTO admin_audit_logs (username, user_id, target_table, target_table_id, action)
					VALUES ('target-as-actor', ?, 'roles', ?, 'update')
					""", id, id.toString());
		});

		mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
				.andExpect(jsonPath("$.data.userHardDeleteEnabled").value(true));

		// 确认邮箱不对：不删
		mockMvc.perform(delete("/api/v1/users/" + id).param("confirmEmail", "wrong@example.com")
						.header("Authorization", "Bearer " + token))
				.andExpect(status().isBadRequest());
		assertThat(count("SELECT COUNT(*) FROM users WHERE id = ?", id)).isEqualTo(1);

		mockMvc.perform(delete("/api/v1/users/" + id).param("confirmEmail", target.getEmail().toUpperCase())
						.header("Authorization", "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.users").value(1))
				.andExpect(jsonPath("$.data.user_roles").value(1))
				.andExpect(jsonPath("$.data.tenant_memberships").value(1));

		assertThat(count("SELECT COUNT(*) FROM users WHERE id = ?", id)).isZero();
		for (String table : List.of("user_roles", "tenant_memberships", "credentials", "federated_identities",
				"user_external_ids", "refresh_tokens", "user_app_assignments", "user_org_memberships")) {
			assertThat(count("SELECT COUNT(*) FROM " + table + " WHERE user_id = ?", id)).as(table).isZero();
		}
		// 目标作为操作人留下的审计保留，user_id 置空、username 还在
		assertThat(count("""
				SELECT COUNT(*) FROM admin_audit_logs
				WHERE target_table = 'roles' AND target_table_id = ? AND user_id IS NULL AND username = 'target-as-actor'
				""", id.toString())).isEqualTo(1);
		// 删除动作本身有审计
		assertThat(count("""
				SELECT COUNT(*) FROM admin_audit_logs
				WHERE target_table = 'users' AND target_table_id = ? AND action = 'delete'
				""", id.toString())).isEqualTo(1);
		assertThat(count("SELECT COUNT(*) FROM audit_events WHERE event_type = 'USER_HARD_DELETED' AND detail::text LIKE ?",
				"%" + id + "%")).isEqualTo(1);
	}

	@Test
	void refusesSelf_systemAccount_andNonPlatformAdmin() throws Exception {
		User self = runCommitted(this::ensureItPlatformAdmin);
		String token = runCommitted(this::platformAdminToken);
		mockMvc.perform(delete("/api/v1/users/" + self.getId()).param("confirmEmail", self.getEmail())
						.header("Authorization", "Bearer " + token))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value(40912));

		User system = runCommitted(() -> seedActiveUser(uniqueEmail()));
		runCommitted(() -> jdbcTemplate.update("UPDATE users SET user_type = 'SYSTEM' WHERE id = ?", system.getId()));
		mockMvc.perform(delete("/api/v1/users/" + system.getId()).param("confirmEmail", system.getEmail())
						.header("Authorization", "Bearer " + token))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value(40910));
		assertThat(count("SELECT COUNT(*) FROM users WHERE id = ?", system.getId())).isEqualTo(1);

		Tenant tenant = runCommitted(() -> seedTenant(uniqueCode("it-tenant"), "Deny Tenant"));
		User tenantAdmin = runCommitted(() -> seedTenantAdmin(tenant.getId()));
		String tenantToken = jwtService.createAccessToken(tenantAdmin.getId(), List.of("tenant.admin"), tenant.getId());
		mockMvc.perform(delete("/api/v1/users/" + system.getId()).param("confirmEmail", system.getEmail())
						.header("Authorization", "Bearer " + tenantToken))
				.andExpect(status().isForbidden());
	}

	private int count(String sql, Object... args) {
		Integer n = jdbcTemplate.queryForObject(sql, Integer.class, args);
		return n == null ? 0 : n;
	}
}
