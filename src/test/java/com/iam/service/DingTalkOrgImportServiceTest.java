package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.dto.DingTalkOrgChangeActionRequest;
import com.iam.config.DingTalkProperties;
import com.iam.config.PostgresAdvisoryLock;
import com.iam.domain.DingTalkMirrorDept;
import com.iam.domain.DingTalkMirrorMembership;
import com.iam.domain.DingTalkMirrorUser;
import com.iam.domain.DingTalkOrgImportBatch;
import com.iam.domain.DingTalkOrgImportMember;
import com.iam.domain.DingTalkOrgImportPendingChange;
import com.iam.domain.DingTalkOrgImportUnit;
import com.iam.domain.DingTalkOrgSyncRun;
import com.iam.domain.OrgUnit;
import com.iam.domain.Tenant;
import com.iam.domain.User;
import com.iam.domain.UserOrgMembership;
import com.iam.dto.DingTalkOrgTreeResponse;
import com.iam.dto.OrgUnitUpdateRequest;
import com.iam.dto.DingTalkOrgImportRequest;
import com.iam.dto.DingTalkOrgImportResultResponse;
import com.iam.dto.OrgUnitCreateRequest;
import com.iam.dto.OrgUnitResponse;
import com.iam.mapper.DingTalkOrgImportMapper;
import com.iam.mapper.DingTalkOrgSyncRunMapper;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DingTalkOrgImportServiceTest {

	private final UUID tenantId = UUID.randomUUID();
	private Tenant tenant;
	private DingTalkOrgImportMapper mapper;
	private DingTalkOrgSyncRunMapper runMapper;
	private OrgUnitMapper orgUnitMapper;
	private UserOrgMembershipMapper membershipMapper;
	private OrgUnitService orgUnitService;
	private OrgUnitMemberService memberService;
	private DingTalkOrgImportUserResolver resolver;
	private PostgresAdvisoryLock lock;
	private PlatformTransactionManager txManager;
	private TenantService tenantService;
	private DingTalkOrgImportService service;
	private final Map<UUID, OrgUnit> units = new HashMap<>();
	private final List<DingTalkOrgImportMember> baseline = new ArrayList<>();

	@BeforeEach
	void setUp() {
		tenant = new Tenant();
		tenant.setId(tenantId);
		tenant.setCode("demo");
		tenant.setStatus("ACTIVE");
		mapper = mock(DingTalkOrgImportMapper.class);
		runMapper = mock(DingTalkOrgSyncRunMapper.class);
		orgUnitMapper = mock(OrgUnitMapper.class);
		membershipMapper = mock(UserOrgMembershipMapper.class);
		orgUnitService = mock(OrgUnitService.class);
		memberService = mock(OrgUnitMemberService.class);
		resolver = mock(DingTalkOrgImportUserResolver.class);
		lock = mock(PostgresAdvisoryLock.class);
		txManager = mock(PlatformTransactionManager.class);
		tenantService = mock(TenantService.class);
		when(tenantService.requireTenant(tenantId)).thenReturn(tenant);
		when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
		when(lock.tryLockXact(DingTalkOrgImportService.LOCK_DINGTALK_ORG_IMPORT)).thenReturn(true);
		when(orgUnitMapper.findById(any())).thenAnswer(inv -> units.get((UUID) inv.getArgument(0)));
		when(mapper.findBatch(any())).thenReturn(new DingTalkOrgImportBatch());
		when(mapper.upsertMember(any())).thenAnswer(inv -> {
			baseline.add(inv.getArgument(0));
			return 1;
		});
		when(mapper.insertMemberIfAbsent(any())).thenAnswer(inv -> {
			baseline.add(inv.getArgument(0));
			return 1;
		});
		when(orgUnitService.create(eq(tenantId), any())).thenAnswer(inv -> {
			OrgUnitCreateRequest r = inv.getArgument(1);
			OrgUnit parent = r.getParentId() == null ? null : units.get(r.getParentId());
			OrgUnit u = unit(r.getCode(), r.getName(), parent);
			OrgUnitResponse resp = new OrgUnitResponse();
			resp.setId(u.getId());
			return resp;
		});
		service = new DingTalkOrgImportService(mapper, runMapper, orgUnitMapper, mock(UserMapper.class),
				membershipMapper, orgUnitService, memberService, tenantService, resolver,
				mock(DingTalkOrgImportChangeDetector.class), mock(AdminAuditService.class), lock, new DingTalkProperties(),
				txManager);
	}

	private OrgUnit unit(String code, String name, OrgUnit parent) {
		OrgUnit u = new OrgUnit();
		u.setId(UUID.randomUUID());
		u.setTenantId(tenantId);
		u.setCode(code);
		u.setName(name);
		u.setStatus("ACTIVE");
		u.setPath(parent == null ? "/" + code : parent.getPath() + "/" + code);
		u.setParentId(parent == null ? null : parent.getId());
		units.put(u.getId(), u);
		return u;
	}

	private void mirrorDept(long id, Long parent, String name) {
		DingTalkMirrorDept d = new DingTalkMirrorDept();
		d.setDingDeptId(id);
		d.setParentDingDeptId(parent);
		d.setName(name);
		d.setStatus("ACTIVE");
		when(mapper.findMirrorDept(id)).thenReturn(d);
	}

	private static DingTalkOrgImportRequest.Unit req(long dept, String name, UUID parentUnit, Long parentDept,
			String... users) {
		DingTalkOrgImportRequest.Unit u = new DingTalkOrgImportRequest.Unit();
		u.setDingDeptId(dept);
		u.setName(name);
		u.setParentOrgUnitId(parentUnit);
		u.setParentDingDeptId(parentDept);
		u.setDingUserids(List.of(users));
		return u;
	}

	private DingTalkOrgImportRequest request(DingTalkOrgImportRequest.Unit... us) {
		DingTalkOrgImportRequest r = new DingTalkOrgImportRequest();
		r.setTenantId(tenantId);
		r.setInitialPassword("Init-Pass-1");
		r.setUnits(new ArrayList<>(List.of(us)));
		return r;
	}

	private static DingTalkMirrorUser mirrorUser(String id) {
		DingTalkMirrorUser u = new DingTalkMirrorUser();
		u.setDingUserid(id);
		u.setName("钉钉-" + id);
		u.setStatus("ACTIVE");
		return u;
	}

	@Test
	void importsRenamedTreeUnderChosenParentAndRecordsBaseline() {
		OrgUnit testRoot = unit("test-env", "测试环境", null);
		mirrorDept(30, 1L, "AI创新部");
		mirrorDept(31, 30L, "AI产品组");
		when(mapper.findMirrorUsers(anyCollection())).thenAnswer(inv -> {
			List<DingTalkMirrorUser> out = new ArrayList<>();
			for (Object id : (java.util.Collection<?>) inv.getArgument(0)) {
				out.add(mirrorUser((String) id));
			}
			return out;
		});
		UUID userA = UUID.randomUUID();
		when(resolver.resolve(eq(tenantId), eq("demo"), any(), eq("Init-Pass-1"))).thenAnswer(inv -> {
			DingTalkMirrorUser d = inv.getArgument(2);
			return "a".equals(d.getDingUserid())
					? new DingTalkOrgImportUserResolver.Outcome(userA, "LINKED", null, "a@x.com", "A")
					: new DingTalkOrgImportUserResolver.Outcome(null, "SKIPPED", "钉钉里没有邮箱", null, null);
		});
		DingTalkMirrorMembership other = new DingTalkMirrorMembership();
		other.setDingUserid("z");
		other.setDingDeptId(30L);
		when(mapper.findMirrorMemberships(eq(List.of(30L)))).thenReturn(List.of(other));

		// 子部门放在前面：服务端按上级先处理
		DingTalkOrgImportResultResponse result = service.importSelection(request(
				req(31, null, null, 30L),
				req(30, "测试环境-AI创新部", testRoot.getId(), null, "a", "b")));

		ArgumentCaptor<OrgUnitCreateRequest> creates = ArgumentCaptor.forClass(OrgUnitCreateRequest.class);
		verify(orgUnitService, times(2)).create(eq(tenantId), creates.capture());
		assertThat(creates.getAllValues().get(0).getCode()).isEqualTo("dti-30");
		assertThat(creates.getAllValues().get(0).getName()).isEqualTo("测试环境-AI创新部");
		assertThat(creates.getAllValues().get(0).getParentId()).isEqualTo(testRoot.getId());
		assertThat(creates.getAllValues().get(1).getName()).isEqualTo("AI产品组");
		UUID unit30 = result.getUnits().get(0).getOrgUnitId();
		assertThat(creates.getAllValues().get(1).getParentId()).isEqualTo(unit30);
		assertThat(result.getUnits().get(0).getPath()).isEqualTo("/test-env/dti-30");
		verify(orgUnitMapper).updateDingDeptId(unit30, 30L);
		verify(mapper, times(2)).insertUnit(any(DingTalkOrgImportUnit.class));
		verify(memberService).addMember(tenantId, unit30, userA);
		assertThat(baseline).anyMatch(m -> "a".equals(m.getDingUserid()) && m.getIncluded() && userA.equals(m.getUserId())
				&& Boolean.TRUE.equals(m.getMembershipAdded()));
		assertThat(baseline).anyMatch(m -> "b".equals(m.getDingUserid()) && !m.getIncluded());
		assertThat(baseline).anyMatch(m -> "z".equals(m.getDingUserid()) && !m.getIncluded());
		ArgumentCaptor<DingTalkOrgImportBatch> batch = ArgumentCaptor.forClass(DingTalkOrgImportBatch.class);
		verify(mapper).updateBatch(batch.capture());
		assertThat(batch.getValue().getStatus()).isEqualTo("SUCCESS");
		assertThat(batch.getValue().getUsersLinked()).isEqualTo(1);
		assertThat(batch.getValue().getUsersSkipped()).isEqualTo(1);
		assertThat(batch.getValue().getUnitsCreated()).isEqualTo(2);
		assertThat(batch.getValue().getDetail()).doesNotContain("Init-Pass-1");
	}

	@Test
	void doesNotOverwriteDingDeptIdAlreadyLinkedElsewhere() {
		mirrorDept(40, 1L, "销售部");
		OrgUnit managed = unit("dd-40", "销售部", null);
		managed.setDingDeptId(40L);
		managed.setTenantId(UUID.randomUUID()); // 在另一个租户
		when(orgUnitMapper.findByDingDeptId(40L)).thenReturn(managed);

		DingTalkOrgImportResultResponse result = service.importSelection(request(req(40, "测试-销售", null, null)));

		assertThat(result.getUnits().get(0).isDingDeptIdRecorded()).isFalse();
		verify(orgUnitMapper, never()).updateDingDeptId(any(), anyLong());
		verify(mapper).insertUnit(any());
	}

	@Test
	void rejectsCyclesMissingParentsAndRunningSyncAndMarksBatchFailed() {
		mirrorDept(30, 1L, "A");
		mirrorDept(31, 30L, "B");
		assertThatThrownBy(() -> service.importSelection(request(req(30, null, null, 31L), req(31, null, null, 30L))))
				.isInstanceOf(BusinessException.class).hasMessageContaining("成环");
		assertThatThrownBy(() -> service.importSelection(request(req(31, null, null, 99L))))
				.isInstanceOf(BusinessException.class).hasMessageContaining("不在本次导入里");

		DingTalkOrgSyncRun running = new DingTalkOrgSyncRun();
		running.setStartedAt(OffsetDateTime.now());
		when(runMapper.findLatestRunning()).thenReturn(running);
		assertThatThrownBy(() -> service.importSelection(request(req(30, null, null, null))))
				.isInstanceOf(BusinessException.class).hasMessageContaining("同步正在进行中");
		verify(orgUnitService, never()).create(any(), any());
		ArgumentCaptor<DingTalkOrgImportBatch> batch = ArgumentCaptor.forClass(DingTalkOrgImportBatch.class);
		verify(mapper, times(3)).updateBatch(batch.capture());
		assertThat(batch.getAllValues()).allMatch(b -> "FAILED".equals(b.getStatus()));
	}

	@Test
	void rejectsWhenAnotherImportHoldsTheLock() {
		mirrorDept(30, 1L, "A");
		when(lock.tryLockXact(anyLong())).thenReturn(false);
		assertThatThrownBy(() -> service.importSelection(request(req(30, null, null, null))))
				.isInstanceOf(BusinessException.class).hasMessageContaining("正在进行");
	}

	@Test
	void linkModeRequiresActiveTargetInTenant() {
		mirrorDept(30, 1L, "A");
		DingTalkOrgImportRequest.Unit u = req(30, null, null, null);
		u.setMode("LINK");
		u.setTargetOrgUnitId(UUID.randomUUID());
		assertThatThrownBy(() -> service.importSelection(request(u)))
				.isInstanceOf(BusinessException.class).hasMessageContaining("不存在");
		when(mapper.findMirrorUsers(anyCollection())).thenReturn(List.of());
		verify(resolver, never()).resolve(any(), anyString(), any(), any());
	}

	// ---------- QE #24 建议项 ----------

	/** 统一初始密码保持不变，只在写库前校验：不合格直接报错，不建导入记录、不拿锁、不建任何人。 */
	@Test
	void weakSharedInitialPasswordIsRejectedBeforeAnyWrite() {
		mirrorDept(30, 1L, "A");
		DingTalkOrgImportRequest weak = request(req(30, null, null, null, "n1"));
		weak.setInitialPassword("12345");

		assertThatThrownBy(() -> service.importSelection(weak)).isInstanceOf(BusinessException.class)
				.hasMessageContaining("至少 6 位").hasMessageNotContaining("12345");
		verify(mapper, never()).insertBatch(any());
		verify(lock, never()).tryLockXact(anyLong());
		verify(resolver, never()).resolve(any(), anyString(), any(), any());
		verify(orgUnitService, never()).create(any(), any());
	}

	@Test
	void sharedInitialPasswordIsPassedToResolverForEveryNewAccount() {
		mirrorDept(30, 1L, "A");
		when(mapper.findMirrorUsers(anyCollection())).thenReturn(List.of(mirrorUser("n1"), mirrorUser("n2")));
		when(resolver.resolve(eq(tenantId), eq("demo"), any(), eq("Init-Pass-1"))).thenAnswer(inv -> {
			DingTalkMirrorUser d = inv.getArgument(2);
			return new DingTalkOrgImportUserResolver.Outcome(UUID.randomUUID(), "CREATED", null, d.getDingUserid() + "@x.com",
					d.getDingUserid());
		});

		DingTalkOrgImportResultResponse result = service.importSelection(request(req(30, null, null, null, "n1", "n2")));

		verify(resolver, times(2)).resolve(eq(tenantId), eq("demo"), any(), eq("Init-Pass-1"));
		assertThat(result.getUsers()).extracting(DingTalkOrgImportResultResponse.UserResult::getAction)
				.containsExactly("CREATED", "CREATED");
		ArgumentCaptor<DingTalkOrgImportBatch> batch = ArgumentCaptor.forClass(DingTalkOrgImportBatch.class);
		verify(mapper).updateBatch(batch.capture());
		assertThat(batch.getValue().getDetail()).doesNotContain("Init-Pass-1");
	}

	/** 建议 2：非正式映射租户不写全局唯一的 org_units.ding_dept_id。 */
	@Test
	void nonFormalMappingTenantDoesNotWriteDingDeptId() {
		tenant.setCode("test-env");
		mirrorDept(30, 1L, "A");

		DingTalkOrgImportResultResponse result = service.importSelection(request(req(30, "测试-A", null, null)));

		assertThat(result.getUnits().get(0).getAction()).isEqualTo("CREATED");
		assertThat(result.getUnits().get(0).isDingDeptIdRecorded()).isFalse();
		verify(orgUnitMapper, never()).updateDingDeptId(any(), anyLong());
		verify(mapper).insertUnit(any());
	}

	/** 建议 3：同租户已有托管部门 dd-&lt;id&gt; 时拒绝 CREATE，提示改用并入。 */
	@Test
	void createRefusedWhenSameTenantAlreadyHasManagedUnitForDept() {
		mirrorDept(40, 1L, "销售部");
		OrgUnit managed = unit("dd-40", "销售部", null);
		when(orgUnitMapper.findByTenantIdAndCode(tenantId, "dd-40")).thenReturn(managed);

		assertThatThrownBy(() -> service.importSelection(request(req(40, "销售部(导入)", null, null))))
				.isInstanceOf(BusinessException.class).hasMessageContaining("并入已有 IAM 部门");
		verify(orgUnitService, never()).create(any(), any());
	}

	/** 建议 8：之前导入过但 IAM 部门已停用，不能再往里加人。 */
	@Test
	void reuseRequiresActiveOrgUnit() {
		mirrorDept(30, 1L, "A");
		DingTalkOrgImportUnit existing = new DingTalkOrgImportUnit();
		existing.setOrgUnitId(UUID.randomUUID());
		existing.setDingDeptId(30L);
		existing.setOrgUnitName("A(已停用)");
		existing.setOrgUnitStatus("DISABLED");
		existing.setProtectedUnit(true);
		when(mapper.findUnitByDingDept(tenantId, 30L)).thenReturn(existing);

		assertThatThrownBy(() -> service.importSelection(request(req(30, null, null, null, "a"))))
				.isInstanceOf(BusinessException.class).hasMessageContaining("已停用");
		verify(memberService, never()).addMember(any(), any(), any());
	}

	/** 建议 9：组织树一次批量查已关联部门，不逐个部门查。 */
	@Test
	void treeLoadsLinkedUnitsInOneQueryAndKeepsResponseContract() {
		DingTalkMirrorDept d1 = new DingTalkMirrorDept();
		d1.setDingDeptId(30L);
		d1.setName("A");
		d1.setStatus("ACTIVE");
		DingTalkMirrorDept d2 = new DingTalkMirrorDept();
		d2.setDingDeptId(31L);
		d2.setParentDingDeptId(30L);
		d2.setName("B");
		d2.setStatus("ACTIVE");
		when(mapper.findMirrorDepts(false)).thenReturn(List.of(d1, d2));
		OrgUnit linked = unit("dd-31", "B", null);
		linked.setDingDeptId(31L);
		when(mapper.findOrgUnitsWithDingDeptId()).thenReturn(List.of(linked));
		DingTalkMirrorUser byEmail = mirrorUser("e");
		byEmail.setUnionId("union-e");
		byEmail.setEmail("e@x.com");
		DingTalkMirrorUser fresh = mirrorUser("f");
		fresh.setUnionId("union-f");
		fresh.setEmail("f@x.com");
		when(mapper.findMirrorUsers(null)).thenReturn(List.of(byEmail, fresh));
		when(mapper.findMirrorMemberships(null)).thenReturn(List.of());
		User existing = new User();
		existing.setId(UUID.randomUUID());
		existing.setEmail("e@x.com");
		when(mapper.findUsersByEmails(anyCollection())).thenReturn(List.of(existing));
		when(mapper.findIdentityLinks(anyString(), anyCollection())).thenReturn(List.of());

		DingTalkOrgTreeResponse tree = service.tree(tenantId);

		verify(mapper, times(1)).findOrgUnitsWithDingDeptId();
		verify(orgUnitMapper, never()).findByDingDeptId(anyLong());
		assertThat(tree.getDepts().get(1).getLinkedOrgUnitId()).isEqualTo(linked.getId());
		assertThat(tree.getUsers()).hasSize(2);
		DingTalkOrgTreeResponse.UserNode e = tree.getUsers().get(0);
		assertThat(e.getMatchedBy()).isEqualTo("email");
		assertThat(e.getIamUserId()).isEqualTo(existing.getId());
		DingTalkOrgTreeResponse.UserNode f = tree.getUsers().get(1);
		assertThat(f.getIamUserId()).isNull();
		assertThat(f.getMatchedBy()).isNull();
	}

	// ---------- 待确认变更 ----------

	private DingTalkOrgImportUnit importedUnit(String mode) {
		OrgUnit u = unit("x-" + mode, "IAM-" + mode, null);
		DingTalkOrgImportUnit iu = new DingTalkOrgImportUnit();
		iu.setOrgUnitId(u.getId());
		iu.setTenantId(tenantId);
		iu.setDingDeptId(50L);
		iu.setImportMode(mode);
		iu.setDingName("钉钉-50");
		iu.setDingStatus("ACTIVE");
		iu.setOrgUnitName(u.getName());
		iu.setOrgUnitStatus("ACTIVE");
		iu.setProtectedUnit(true);
		when(mapper.findUnit(u.getId())).thenReturn(iu);
		return iu;
	}

	private DingTalkOrgImportPendingChange pending(DingTalkOrgImportUnit unit, String type, String userid, String newValue) {
		DingTalkOrgImportPendingChange c = new DingTalkOrgImportPendingChange();
		c.setId(UUID.randomUUID());
		c.setTenantId(tenantId);
		c.setOrgUnitId(unit.getOrgUnitId());
		c.setDingDeptId(unit.getDingDeptId());
		c.setChangeType(type);
		c.setDingUserid(userid);
		c.setSubjectKey(userid == null ? "" : userid);
		c.setNewValue(newValue);
		c.setStatus("PENDING");
		when(mapper.findPendingChange(c.getId())).thenReturn(c);
		when(mapper.resolvePendingChange(eq(c.getId()), anyString(), any(), any(), anyString())).thenReturn(1);
		return c;
	}

	private void baselineMember(DingTalkOrgImportUnit unit, String userid, UUID userId, boolean membershipAdded) {
		DingTalkOrgImportMember m = new DingTalkOrgImportMember();
		m.setOrgUnitId(unit.getOrgUnitId());
		m.setDingUserid(userid);
		m.setUserId(userId);
		m.setIncluded(true);
		m.setMembershipAdded(membershipAdded);
		when(mapper.findMembers(unit.getOrgUnitId())).thenReturn(List.of(m));
		UserOrgMembership om = new UserOrgMembership();
		om.setOrgUnitId(unit.getOrgUnitId());
		om.setUserId(userId);
		when(membershipMapper.findByTenantIdAndUserId(tenantId, userId)).thenReturn(List.of(om));
	}

	/** 建议 7：LINK 部门里导入前就有的成员关系，应用「离开」时不删。 */
	@Test
	void memberLeftKeepsMembershipThatExistedBeforeImport() {
		DingTalkOrgImportUnit unit = importedUnit("LINKED");
		UUID userId = UUID.randomUUID();
		baselineMember(unit, "m1", userId, false);
		DingTalkOrgImportPendingChange c = pending(unit, "MEMBER_LEFT", "m1", null);

		service.applyChange(c.getId(), null);

		verify(memberService, never()).removeMember(any(), any(), any());
		verify(mapper).deleteMember(unit.getOrgUnitId(), "m1");
		ArgumentCaptor<String> note = ArgumentCaptor.forClass(String.class);
		verify(mapper).resolvePendingChange(eq(c.getId()), eq("APPLIED"), any(), any(), note.capture());
		assertThat(note.getValue()).contains("成员关系保留");
	}

	@Test
	void memberLeftRemovesMembershipAddedByImport() {
		DingTalkOrgImportUnit unit = importedUnit("CREATED");
		UUID userId = UUID.randomUUID();
		baselineMember(unit, "m2", userId, true);
		DingTalkOrgImportPendingChange c = pending(unit, "MEMBER_LEFT", "m2", null);

		service.applyChange(c.getId(), null);

		verify(memberService).removeMember(tenantId, unit.getOrgUnitId(), userId);
	}

	/** 建议 7：LINK（导入前就有的手工部门）应用「钉钉部门撤销」只停止跟踪，不停用部门；CREATED 照旧停用。 */
	@Test
	void deptRemovedOnLinkedUnitOnlyStopsTracking() {
		DingTalkOrgImportUnit linked = importedUnit("LINKED");
		DingTalkOrgImportPendingChange c = pending(linked, "DEPT_REMOVED", null, "REMOVED");

		service.applyChange(c.getId(), null);

		verify(orgUnitService, never()).softDelete(any(), any());
		verify(mapper).updateUnitTracking(linked.getOrgUnitId(), false, "钉钉-50", null, "REMOVED");

		DingTalkOrgImportUnit created = importedUnit("CREATED");
		DingTalkOrgImportPendingChange c2 = pending(created, "DEPT_REMOVED", null, "REMOVED");
		service.applyChange(c2.getId(), null);
		verify(orgUnitService).softDelete(tenantId, created.getOrgUnitId());
	}

	/** 建议 11：应用改名按导入同样的 128 字符上限截断。 */
	@Test
	void deptRenamedIsTruncatedToMaxName() {
		DingTalkOrgImportUnit unit = importedUnit("CREATED");
		String longName = "长".repeat(DingTalkOrgImportService.MAX_NAME + 20);
		DingTalkOrgImportPendingChange c = pending(unit, "DEPT_RENAMED", null, longName);

		service.applyChange(c.getId(), null);

		ArgumentCaptor<OrgUnitUpdateRequest> upd = ArgumentCaptor.forClass(OrgUnitUpdateRequest.class);
		verify(orgUnitService).update(eq(tenantId), eq(unit.getOrgUnitId()), upd.capture());
		assertThat(upd.getValue().getName()).hasSize(DingTalkOrgImportService.MAX_NAME);
		verify(mapper).updateUnitBaseline(unit.getOrgUnitId(), longName, null, "ACTIVE");
	}

	/** 应用「新成员」仍用管理员填写的统一初始密码；不合格在写库前直接拒绝。 */
	@Test
	void memberJoinedUsesSharedPasswordAndRejectsWeakOneUpfront() {
		DingTalkOrgImportUnit unit = importedUnit("CREATED");
		DingTalkOrgImportPendingChange c = pending(unit, "MEMBER_JOINED", "j1", "j1");
		when(mapper.findMirrorUsers(anyCollection())).thenReturn(List.of(mirrorUser("j1")));

		DingTalkOrgChangeActionRequest weak = new DingTalkOrgChangeActionRequest();
		weak.setInitialPassword("abc");
		assertThatThrownBy(() -> service.applyChange(c.getId(), weak)).isInstanceOf(BusinessException.class)
				.hasMessageContaining("至少 6 位");
		verify(lock, never()).tryLockXact(anyLong());
		verify(resolver, never()).resolve(any(), anyString(), any(), any());

		UUID newUser = UUID.randomUUID();
		when(resolver.resolve(eq(tenantId), eq("demo"), any(), eq("Join-Pass-2"))).thenReturn(
				new DingTalkOrgImportUserResolver.Outcome(newUser, "CREATED", null, "j1@x.com", "J1"));
		when(membershipMapper.findByTenantIdAndUserId(tenantId, newUser)).thenReturn(List.of());
		DingTalkOrgChangeActionRequest ok = new DingTalkOrgChangeActionRequest();
		ok.setInitialPassword("Join-Pass-2");

		service.applyChange(c.getId(), ok);

		assertThat(baseline).anyMatch(m -> "j1".equals(m.getDingUserid()) && Boolean.TRUE.equals(m.getMembershipAdded()));
		ArgumentCaptor<String> note = ArgumentCaptor.forClass(String.class);
		verify(mapper).resolvePendingChange(eq(c.getId()), eq("APPLIED"), any(), any(), note.capture());
		assertThat(note.getValue()).doesNotContain("Join-Pass-2").contains("已新建账号");
	}
}
