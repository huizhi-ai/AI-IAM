package com.iam.service;

import com.iam.client.FxiaokeClient;
import com.iam.client.fxiaoke.FxiaokeConstants;
import com.iam.client.fxiaoke.FxiaokeEmployee;
import com.iam.common.BusinessException;
import com.iam.common.EmailNormalizer;
import com.iam.config.FxiaokeProperties;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.User;
import com.iam.domain.UserTypes;
import com.iam.dto.FxiaokeAuthorizeUrlResponse;
import com.iam.dto.FxiaokeSsoLoginRequest;
import com.iam.dto.LoginResponse;
import com.iam.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 纷享销客免登。
 * <p>日志约定：不做脱敏（openUserId / 邮箱 / 手机 / userId 原样输出），但授权码 code、appSecret、
 * corpAccessToken、permanentCode 等密钥类数据一律不打印。每条日志写清楚：谁（openUserId、纷享员工姓名/邮箱、
 * IAM 用户）、做什么（哪个步骤）、成功/失败、原因，以及 tenant / app 上下文。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FxiaokeSsoService {

	private static final SecureRandom STATE_RANDOM = new SecureRandom();

	private final FxiaokeProperties fxiaokeProperties;
	private final FxiaokeClient fxiaokeClient;
	private final FxiaokeAccountProvisioner accountProvisioner;
	private final UserMapper userMapper;
	private final AuthService authService;
	private final SsoStateService ssoStateService;
	private final AuditService auditService;

	public FxiaokeAuthorizeUrlResponse createAuthorizeUrl(String requestBaseUrl) {
		if (!fxiaokeProperties.isSsoConfigured()) {
			log.warn("Fxiaoke SSO authorize-url failed: fxiaoke SSO is not enabled or not configured "
					+ "(enabled={}, fxiaokeAppId={}, appSecretConfigured={}), requestBaseUrl={}",
					fxiaokeProperties.isEnabled(), fxiaokeProperties.getAppId(),
					StringUtils.hasText(fxiaokeProperties.getAppSecret()), requestBaseUrl);
			throw BusinessException.ssoFailed("纷享销客免登未启用或未配置");
		}
		String publicBaseUrl = resolvePublicBaseUrl(requestBaseUrl);
		String redirectPath = fxiaokeProperties.getRedirectPath();
		if (!StringUtils.hasText(redirectPath)) {
			redirectPath = "/sso/fxiaoke";
		}
		if (!redirectPath.startsWith("/")) {
			redirectPath = "/" + redirectPath;
		}
		String redirectUrl = publicBaseUrl + redirectPath;
		String state = createState();
		String authorizeUrl = UriComponentsBuilder
				.fromUriString(fxiaokeProperties.normalizedBaseUrl() + "/oauth2.0/authorize")
				.queryParam("responseType", "code")
				.queryParam("appId", fxiaokeProperties.getAppId())
				.queryParam("redirectUrl", redirectUrl)
				.queryParam("state", state)
				.queryParam("thirdTraceId", UUID.randomUUID().toString())
				.build()
				.encode()
				.toUriString();
		ssoStateService.save(state, FxiaokeConstants.PROVIDER);
		log.info("Fxiaoke SSO authorize-url issued: state={}, redirectUrl={}, fxiaokeAppId={}",
				state, redirectUrl, fxiaokeProperties.getAppId());
		return new FxiaokeAuthorizeUrlResponse(authorizeUrl, state);
	}

	public LoginResponse loginByFxiaokeCode(FxiaokeSsoLoginRequest request) {
		UUID requestedTenantId = request.getTenantId();
		String app = request.getApp();
		if (!fxiaokeProperties.isSsoConfigured()) {
			log.warn("Fxiaoke SSO login failed: fxiaoke SSO is not enabled or not configured "
					+ "(enabled={}, fxiaokeAppId={}, appSecretConfigured={}); state={}, requestedTenantId={}, app={}",
					fxiaokeProperties.isEnabled(), fxiaokeProperties.getAppId(),
					StringUtils.hasText(fxiaokeProperties.getAppSecret()),
					request.getState(), requestedTenantId, app);
			throw BusinessException.ssoFailed("纷享销客免登未启用或未配置");
		}

		try {
			ssoStateService.consume(request.getState(), FxiaokeConstants.PROVIDER);
		}
		catch (BusinessException ex) {
			log.warn("Fxiaoke SSO login failed at state validation: state={} was rejected, reason={}; "
					+ "requestedTenantId={}, app={}",
					request.getState(), ex.getMessage(), requestedTenantId, app);
			throw ex;
		}

		String openUserId;
		try {
			openUserId = fxiaokeClient.resolveOpenUserIdByCode(request.getCode());
		}
		catch (BusinessException ex) {
			log.warn("Fxiaoke SSO login failed at code exchange: fxiaoke did not resolve the authorization code "
					+ "to an openUserId (code not logged), reason={}; fxiaokeAppId={}, state={}, requestedTenantId={}, app={}",
					ex.getMessage(), fxiaokeProperties.getAppId(), request.getState(), requestedTenantId, app);
			throw ex;
		}
		catch (RuntimeException ex) {
			log.error("Fxiaoke SSO login failed at code exchange: unexpected error calling fxiaoke user-info-by-code "
					+ "API (code not logged), error={}: {}; fxiaokeAppId={}, state={}, requestedTenantId={}, app={}",
					ex.getClass().getName(), ex.getMessage(), fxiaokeProperties.getAppId(), request.getState(),
					requestedTenantId, app, ex);
			throw ex;
		}

		boolean firstLogin = false;
		LoginPath loginPath = LoginPath.EXISTING_IDENTITY;
		FxiaokeEmployee employee = null;
		FederatedIdentity identity = accountProvisioner.findByOpenUserId(openUserId);
		if (identity == null) {
			FirstLogin first = resolveFirstLogin(openUserId, request);
			identity = first.identity();
			employee = first.employee();
			loginPath = first.path();
			firstLogin = true;
		}

		User user = userMapper.findById(identity.getUserId());
		if (user == null || !"ACTIVE".equals(user.getStatus())) {
			if (user == null) {
				log.warn("Fxiaoke SSO login rejected: openUserId={} is linked to IAM userId={} but that user does "
						+ "not exist (identityId={}, identityEmail={}); requestedTenantId={}, app={}",
						openUserId, identity.getUserId(), identity.getId(), identity.getEmail(), requestedTenantId, app);
			}
			else {
				log.warn("Fxiaoke SSO login rejected: IAM user is not ACTIVE (userId={}, username={}, displayName={}, "
						+ "email={}, status={}), linked via openUserId={}; requestedTenantId={}, app={}",
						user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(), user.getStatus(),
						openUserId, requestedTenantId, app);
			}
			auditService.record(AuditService.SSO_FAILURE, request.getTenantId(), identity.getUserId(), false, null);
			throw BusinessException.ssoFailed("账号已停用，请联系管理员");
		}

		if (UserTypes.isSystem(user)) {
			log.warn("Fxiaoke SSO login rejected: openUserId={} is linked to a system account (userId={}, username={}), "
					+ "which can only sign in with username and password; requestedTenantId={}, app={}",
					openUserId, user.getId(), user.getUsername(), requestedTenantId, app);
			auditService.record(AuditService.SSO_FAILURE, request.getTenantId(), user.getId(), false, null);
			throw BusinessException.ssoFailed("系统账号只能用用户名和密码登录");
		}

		LoginResponse response;
		try {
			response = authService.issueLoginForUser(
					user, request.getTenantId(), request.getApp(), AuthService.AUTH_METHOD_FXIAOKE);
		}
		catch (BusinessException ex) {
			log.warn("Fxiaoke SSO login failed at session issuance: IAM user (userId={}, username={}, displayName={}, "
					+ "email={}) linked via openUserId={} could not log in to requestedTenantId={}, app={}, reason={}",
					user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(), openUserId,
					requestedTenantId, app, ex.getMessage());
			throw ex;
		}
		UUID tenantId = response.getUser() != null ? response.getUser().getTenantId() : request.getTenantId();
		auditService.record(AuditService.SSO_SUCCESS, tenantId, user.getId(), true, null);
		backfillPhone(user, employee, loginPath, openUserId, tenantId, requestedTenantId, app);
		log.info("Fxiaoke SSO login succeeded: openUserId={} logged in as IAM user (userId={}, username={}, "
				+ "displayName={}, email={}, phone={}), tenantId={}, app={}, firstLogin={}, path={}",
				openUserId, user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(), user.getPhone(),
				tenantId, app, firstLogin, loginPath.step());
		return response;
	}

	/** 本次登录走的路径，用于手机号回填和日志里的“哪个步骤”。 */
	enum LoginPath {
		/** 已有 FXIAOKE 身份（按 openUserId 找到）。 */
		EXISTING_IDENTITY("existing-identity"),
		/** 首登按邮箱绑定已有用户（含并发下别人刚绑定好的复用）。 */
		LINK_EXISTING_BY_EMAIL("link-existing-by-email"),
		/** 首登新建用户：建号时已写入手机号。 */
		AUTO_PROVISION("auto-provision"),
		/** 首登新建时撞上并发请求已建好的身份，复用之。 */
		CONCURRENT_PROVISION_REUSE("auto-provision-concurrent-reuse");

		private final String step;

		LoginPath(String step) {
			this.step = step;
		}

		String step() {
			return step;
		}
	}

	/** 首登结果：身份 + 首登时已查到的纷享员工（供手机号回填复用，避免再调一次纷享）+ 路径。 */
	private record FirstLogin(FederatedIdentity identity, FxiaokeEmployee employee, LoginPath path) {
	}

	/**
	 * 手机号回填：每次纷享登录成功后，若 IAM 用户手机号为空（null/空白）且纷享返回了非空手机号，写入纷享返回的值
	 * （只去首尾空白，不做格式规范化，例如 {@code +86-13800000000}）；已有手机号绝不覆盖（SQL 条件保证）。
	 * 这里的任何失败（查纷享员工失败、手机号超长、写库失败）都只记 warn，绝不影响本次登录。
	 * <ul>
	 * <li>已有身份：用户已有手机号时直接跳过，不额外调纷享；否则查一次纷享员工。</li>
	 * <li>按邮箱绑定 / 并发首登复用：复用首登时已查到的员工信息，不额外调纷享。</li>
	 * <li>新建用户：建号时已写入（超长时建号那一步已跳过并记 warn），这里不重复处理。</li>
	 * </ul>
	 */
	private void backfillPhone(User user, FxiaokeEmployee knownEmployee, LoginPath path, String openUserId,
			UUID tenantId, UUID requestedTenantId, String app) {
		if (path == LoginPath.AUTO_PROVISION) {
			return;
		}
		String step = path.step();
		String tenantCode = fxiaokeProperties.getDefaultTenantCode();
		if (StringUtils.hasText(user.getPhone())) {
			log.debug("Fxiaoke SSO phone backfill not needed ({}): IAM user (userId={}, email={}) already has phone={}, "
					+ "not overwritten; openUserId={}, tenantId={}, app={}",
					step, user.getId(), user.getEmail(), user.getPhone(), openUserId, tenantId, app);
			return;
		}
		FxiaokeEmployee employee = knownEmployee;
		if (employee == null) {
			try {
				employee = fxiaokeClient.queryEmployeeByOpenUserId(openUserId);
			}
			catch (RuntimeException ex) {
				log.warn("Fxiaoke SSO phone backfill failed at employee lookup ({}): IAM user (userId={}, username={}, "
						+ "displayName={}, email={}) logged in via openUserId={} has no phone, but querying the fxiaoke "
						+ "employee (PersonnelObj) failed, error={}: {}; login continues, phone left empty; tenantId={}, "
						+ "tenantCode={}, requestedTenantId={}, app={}",
						step, user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(), openUserId,
						ex.getClass().getName(), ex.getMessage(), tenantId, tenantCode, requestedTenantId, app);
				return;
			}
		}
		String phone = employee == null ? null : FxiaokeAccountProvisioner.phoneForStorage(employee.getPhone());
		if (phone == null) {
			log.debug("Fxiaoke SSO phone backfill not possible ({}): IAM user (userId={}, email={}) has no phone and "
					+ "fxiaoke returned no phone for openUserId={} (fxiaoke name={}, email={}); tenantId={}, app={}",
					step, user.getId(), user.getEmail(), openUserId, employee == null ? null : employee.getName(),
					employee == null ? null : employee.getEmail(), tenantId, app);
			return;
		}
		if (!FxiaokeAccountProvisioner.phoneFitsColumn(phone)) {
			log.warn("Fxiaoke SSO phone backfill skipped ({}): IAM user (userId={}, username={}, displayName={}, "
					+ "email={}) logged in via openUserId={} has no phone, but fxiaoke phone {} has {} characters, longer "
					+ "than users.phone VARCHAR({}); not written, login continues; tenantId={}, tenantCode={}, "
					+ "requestedTenantId={}, app={}",
					step, user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(), openUserId, phone,
					FxiaokeAccountProvisioner.phoneLength(phone), FxiaokeAccountProvisioner.MAX_PHONE_LEN, tenantId,
					tenantCode, requestedTenantId, app);
			return;
		}
		int updated;
		try {
			updated = userMapper.fillPhoneIfBlank(user.getId(), phone);
		}
		catch (RuntimeException ex) {
			log.warn("Fxiaoke SSO phone backfill failed at users.phone update ({}): could not write fxiaoke phone {} "
					+ "to IAM user (userId={}, username={}, displayName={}, email={}) logged in via openUserId={}, "
					+ "error={}: {}; login continues, phone left empty; tenantId={}, tenantCode={}, requestedTenantId={}, "
					+ "app={}",
					step, phone, user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(), openUserId,
					ex.getClass().getName(), ex.getMessage(), tenantId, tenantCode, requestedTenantId, app);
			return;
		}
		if (updated == 1) {
			user.setPhone(phone);
			log.info("Fxiaoke SSO phone backfill ({}): set phone={} from fxiaoke on IAM user (userId={}, username={}, "
					+ "displayName={}, email={}) whose phone was empty; openUserId={}, tenantId={}, tenantCode={}, app={}",
					step, phone, user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(), openUserId,
					tenantId, tenantCode, app);
		}
		else {
			log.info("Fxiaoke SSO phone backfill ({}): fxiaoke phone {} not written to IAM user (userId={}, email={}) "
					+ "because users.phone is no longer empty (set concurrently) or the user row is gone; existing "
					+ "phone not overwritten; openUserId={}, tenantId={}, app={}",
					step, phone, user.getId(), user.getEmail(), openUserId, tenantId, app);
		}
	}

	/**
	 * openUserId 尚无身份时：
	 * <ul>
	 * <li>link-existing-by-email 关：与原来完全一致（auto-provision 关则拒绝且不查员工，开则新建用户）。</li>
	 * <li>开：先按员工邮箱绑定已有 ACTIVE 用户（不受 auto-provision 影响，绑定不算开通）；
	 * 没有同邮箱用户时再走原逻辑（auto-provision 关则拒绝，开则新建）。</li>
	 * </ul>
	 */
	private FirstLogin resolveFirstLogin(String openUserId, FxiaokeSsoLoginRequest request) {
		UUID requestedTenantId = request.getTenantId();
		String app = request.getApp();
		if (!fxiaokeProperties.isLinkExistingByEmail()) {
			if (!fxiaokeProperties.isAutoProvision()) {
				log.warn("Fxiaoke SSO login rejected: openUserId={} is not linked to any IAM user and auto-provision "
						+ "is disabled (IAM_FXIAOKE_AUTO_PROVISION=false, IAM_FXIAOKE_LINK_EXISTING_BY_EMAIL=false); "
						+ "tenantCode={}, requestedTenantId={}, app={}",
						openUserId, fxiaokeProperties.getDefaultTenantCode(), requestedTenantId, app);
				throw BusinessException.ssoFailed("账号未开通，请联系管理员");
			}
			return createOrReuseIdentity(openUserId, queryEmployee(openUserId, requestedTenantId, app),
					requestedTenantId, app);
		}
		FxiaokeEmployee employee = queryEmployee(openUserId, requestedTenantId, app);
		FederatedIdentity linked = linkExistingUser(openUserId, employee, request);
		if (linked != null) {
			return new FirstLogin(linked, employee, LoginPath.LINK_EXISTING_BY_EMAIL);
		}
		if (!fxiaokeProperties.isAutoProvision()) {
			log.warn("Fxiaoke SSO login rejected: openUserId={} (fxiaoke name={}, email={}, phone={}) is not linked to "
					+ "any IAM user, link-existing-by-email found no IAM user to link (no real email or no IAM user with "
					+ "that email) and auto-provision is disabled (IAM_FXIAOKE_AUTO_PROVISION=false); tenantCode={}, "
					+ "requestedTenantId={}, app={}",
					openUserId, employee.getName(), employee.getEmail(), employee.getPhone(),
					fxiaokeProperties.getDefaultTenantCode(), requestedTenantId, app);
			throw BusinessException.ssoFailed("账号未开通，请联系管理员");
		}
		return createOrReuseIdentity(openUserId, employee, requestedTenantId, app);
	}

	private FxiaokeEmployee queryEmployee(String openUserId, UUID requestedTenantId, String app) {
		String tenantCode = fxiaokeProperties.getDefaultTenantCode();
		try {
			return fxiaokeClient.queryEmployeeByOpenUserId(openUserId);
		}
		catch (BusinessException ex) {
			log.warn("Fxiaoke SSO first login failed at employee lookup: cannot link or auto-provision openUserId={} "
					+ "because the fxiaoke employee query failed, reason={}; tenantCode={}, requestedTenantId={}, app={}",
					openUserId, ex.getMessage(), tenantCode, requestedTenantId, app);
			throw ex;
		}
		catch (RuntimeException ex) {
			log.error("Fxiaoke SSO first login failed at employee lookup: unexpected error querying fxiaoke employee "
					+ "for openUserId={}, error={}: {}; tenantCode={}, requestedTenantId={}, app={}",
					openUserId, ex.getClass().getName(), ex.getMessage(), tenantCode, requestedTenantId, app, ex);
			throw ex;
		}
	}

	/** @return 绑定（或并发下别人已绑定）的身份；没有可绑定的同邮箱用户时返回 null；拒绝时记日志、审计并抛错。 */
	private FederatedIdentity linkExistingUser(String openUserId, FxiaokeEmployee employee,
			FxiaokeSsoLoginRequest request) {
		UUID requestedTenantId = request.getTenantId();
		String app = request.getApp();
		String tenantCode = fxiaokeProperties.getDefaultTenantCode();
		FxiaokeAccountProvisioner.LinkResult result;
		try {
			result = accountProvisioner.linkExistingUserByEmail(
					openUserId, employee.getName(), employee.getEmail(), employee.getPhone());
		}
		catch (DuplicateKeyException ex) {
			// 并发首登：另一请求已提交同一 openUserId 的身份（或成员/角色行），本事务已回滚，重查即可
			FederatedIdentity identity = accountProvisioner.findByOpenUserId(openUserId);
			if (identity != null) {
				log.info("Fxiaoke SSO first login: concurrent request already linked openUserId={} (fxiaoke name={}, "
						+ "email={}, phone={}) to IAM userId={}; reusing that identity; tenantCode={}, "
						+ "requestedTenantId={}, app={}",
						openUserId, employee.getName(), employee.getEmail(), employee.getPhone(), identity.getUserId(),
						tenantCode, requestedTenantId, app);
				return identity;
			}
			log.warn("Fxiaoke SSO first login failed at link-existing-by-email: unique constraint conflict while linking "
					+ "fxiaoke employee (openUserId={}, name={}, email={}, phone={}) to an existing IAM user, and no "
					+ "identity for this openUserId exists after rollback; tenantCode={}, requestedTenantId={}, app={}, "
					+ "cause={}",
					openUserId, employee.getName(), employee.getEmail(), employee.getPhone(), tenantCode,
					requestedTenantId, app, ex.getMostSpecificCause().getMessage());
			throw BusinessException.ssoFailed("纷享账号绑定冲突，请稍后重试或联系管理员");
		}
		catch (BusinessException ex) {
			log.warn("Fxiaoke SSO first login failed at link-existing-by-email: cannot link fxiaoke employee "
					+ "(openUserId={}, name={}, email={}, phone={}) to an existing IAM user, reason={}; tenantCode={}, "
					+ "requestedTenantId={}, app={}",
					openUserId, employee.getName(), employee.getEmail(), employee.getPhone(), ex.getMessage(),
					tenantCode, requestedTenantId, app);
			throw ex;
		}
		switch (result.outcome()) {
			case LINKED -> {
				User user = result.matchedUser();
				log.info("Fxiaoke SSO first login: linked fxiaoke employee (openUserId={}, name={}, email={}, phone={}) "
						+ "to existing IAM user {} by email {} (identityId={}); tenant (code={}, id={}), membership {}, "
						+ "defaultRoles={}, defaultApps={}; requestedTenantId={}, app={}",
						openUserId, employee.getName(), employee.getEmail(), employee.getPhone(), describeUser(user),
						result.normalizedEmail(), result.identity() == null ? null : result.identity().getId(),
						result.tenant() == null ? tenantCode : result.tenant().getCode(), result.tenantId(),
						result.membershipCreated() ? "created" : "already ACTIVE", result.grantedRoles(),
						result.grantedApps(), requestedTenantId, app);
				auditService.record(AuditService.SSO_IDENTITY_LINKED, result.tenantId(), result.userId(), true,
						"{\"provider\":\"" + FxiaokeConstants.PROVIDER + "\",\"matchedBy\":\"email\"}");
				return result.identity();
			}
			case REJECTED -> {
				log.warn("Fxiaoke SSO first login rejected at link-existing-by-email: fxiaoke employee (openUserId={}, "
						+ "name={}, email={}, phone={}) was not linked, reason={} ({}); email {} matches {} IAM user(s): {}; "
						+ "matched user's default-tenant membership status={}, already bound to other fxiaoke "
						+ "openUserId={}; tenant (code={}, id={}), requestedTenantId={}, app={}",
						openUserId, employee.getName(), employee.getEmail(), employee.getPhone(),
						result.reason(), result.message(), result.normalizedEmail(),
						result.matches() == null ? 0 : result.matches().size(), describeUsers(result.matches()),
						result.membershipStatus(), result.otherFxiaokeSubject(),
						result.tenant() == null ? tenantCode : result.tenant().getCode(), result.tenantId(),
						requestedTenantId, app);
				if (result.userId() != null) {
					auditService.record(AuditService.SSO_FAILURE, request.getTenantId(), result.userId(), false,
							"{\"provider\":\"" + FxiaokeConstants.PROVIDER + "\",\"reason\":\"LINK_"
									+ result.reason().name() + "\"}");
				}
				throw BusinessException.ssoFailed(result.message());
			}
			default -> {
				log.info("Fxiaoke SSO first login: link-existing-by-email found nothing to link for fxiaoke employee "
						+ "(openUserId={}, name={}, email={}, phone={}): {}; falling back to auto-provision={}; "
						+ "tenantCode={}, requestedTenantId={}, app={}",
						openUserId, employee.getName(), employee.getEmail(), employee.getPhone(),
						result.normalizedEmail() == null
								? "no real email (empty or @fxiaoke.local placeholder)"
								: "no IAM user has email " + result.normalizedEmail(),
						fxiaokeProperties.isAutoProvision(), tenantCode, requestedTenantId, app);
				return null;
			}
		}
	}

	private static String describeUsers(List<User> users) {
		if (users == null || users.isEmpty()) {
			return "[]";
		}
		return users.stream().map(FxiaokeSsoService::describeUser).collect(Collectors.joining(", ", "[", "]"));
	}

	private static String describeUser(User user) {
		if (user == null) {
			return "<none>";
		}
		return "user(id=" + user.getId()
				+ ", username=" + user.getUsername()
				+ ", displayName=" + user.getDisplayName()
				+ ", email=" + user.getEmail()
				+ ", status=" + user.getStatus() + ")";
	}

	private FirstLogin createOrReuseIdentity(String openUserId, FxiaokeEmployee employee,
			UUID requestedTenantId, String app) {
		String tenantCode = fxiaokeProperties.getDefaultTenantCode();
		try {
			FederatedIdentity created = accountProvisioner.createForOpenUserId(
					openUserId,
					employee.getName(),
					employee.getEmail(),
					employee.getPhone());
			return new FirstLogin(created, employee, LoginPath.AUTO_PROVISION);
		}
		catch (DuplicateKeyException ex) {
			FederatedIdentity identity = accountProvisioner.findByOpenUserId(openUserId);
			if (identity != null) {
				log.info("Fxiaoke SSO first login: concurrent request already provisioned openUserId={} "
						+ "(fxiaoke name={}, email={}) as IAM userId={}; reusing that identity; tenantCode={}, "
						+ "requestedTenantId={}, app={}",
						openUserId, employee.getName(), employee.getEmail(), identity.getUserId(), tenantCode,
						requestedTenantId, app);
				return new FirstLogin(identity, employee, LoginPath.CONCURRENT_PROVISION_REUSE);
			}
			String conflictEmail = FxiaokeAccountProvisioner.resolveProvisionEmail(openUserId, employee.getEmail());
			log.warn("Fxiaoke SSO first login failed at auto-provision: cannot create IAM user for fxiaoke employee "
					+ "(openUserId={}, name={}, email={}, phone={}) because email {} is already used by an existing IAM "
					+ "user that is not linked to this fxiaoke account: {}; tenantCode={}, requestedTenantId={}, app={}, "
					+ "cause={}",
					openUserId, employee.getName(), employee.getEmail(), employee.getPhone(), conflictEmail,
					describeExistingUserByEmail(conflictEmail), tenantCode, requestedTenantId, app,
					ex.getMostSpecificCause().getMessage());
			throw BusinessException.ssoFailed("该纷享账号的邮箱与已有用户冲突，请联系管理员");
		}
		catch (BusinessException ex) {
			log.warn("Fxiaoke SSO first login failed at auto-provision: cannot create IAM user for fxiaoke employee "
					+ "(openUserId={}, name={}, email={}, phone={}), reason={}; tenantCode={}, requestedTenantId={}, app={}",
					openUserId, employee.getName(), employee.getEmail(), employee.getPhone(), ex.getMessage(),
					tenantCode, requestedTenantId, app);
			throw ex;
		}
	}

	/** 只读查询（按邮箱忽略大小写，列出全部匹配），仅用于把冲突的已有用户写进日志；查询失败不影响原有行为。 */
	private String describeExistingUserByEmail(String email) {
		String normalized = EmailNormalizer.normalize(email);
		if (normalized == null) {
			return "<no email to look up>";
		}
		try {
			List<User> existing = userMapper.findAllByEmailIgnoreCase(normalized);
			if (existing == null || existing.isEmpty()) {
				return "<no IAM user found by email " + normalized + ", conflict is on another unique key>";
			}
			return existing.size() + " existing IAM user(s) with that email case-insensitively: " + describeUsers(existing);
		}
		catch (RuntimeException lookupEx) {
			return "<lookup of existing IAM user by email " + normalized + " failed: "
					+ lookupEx.getClass().getName() + ": " + lookupEx.getMessage() + ">";
		}
	}

	private String resolvePublicBaseUrl(String requestBaseUrl) {
		String configured = normalizeBaseUrl(fxiaokeProperties.getPublicBaseUrl());
		if (StringUtils.hasText(configured)) {
			return configured;
		}
		String current = normalizeBaseUrl(requestBaseUrl);
		if (StringUtils.hasText(current)) {
			return current;
		}
		log.warn("Fxiaoke SSO authorize-url failed: cannot determine public base URL for the redirect "
				+ "(IAM_FXIAOKE_PUBLIC_BASE_URL is empty and request base URL is empty, requestBaseUrl={})",
				requestBaseUrl);
		throw BusinessException.ssoFailed("无法生成纷享销客授权地址，请配置 IAM_FXIAOKE_PUBLIC_BASE_URL");
	}

	private static String normalizeBaseUrl(String baseUrl) {
		if (!StringUtils.hasText(baseUrl)) {
			return "";
		}
		String base = baseUrl.trim();
		while (base.endsWith("/")) {
			base = base.substring(0, base.length() - 1);
		}
		return base;
	}

	/**
	 * 纷享 OAuth 的 state 只接受字母数字：base64url 里的 '-'、'_' 会被 /oauth2.0/authorize 拒绝
	 * （errorCode 10006 "the parameter state is missing or illegal"）。用 16 字节随机数的小写 hex，32 位 [0-9a-f]。
	 */
	static String createState() {
		byte[] bytes = new byte[16];
		STATE_RANDOM.nextBytes(bytes);
		return HexFormat.of().formatHex(bytes);
	}
}
