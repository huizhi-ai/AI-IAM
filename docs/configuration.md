# Configuration Reference / 配置参考

[中文](#配置参考) | [English](#configuration-reference)

## 配置参考

后端所有配置通过环境变量注入（Spring Boot 不会自动读取 `.env` 文件，请在 shell 中
export、配置到 IDE 运行环境，或由 docker compose 的 `env_file` 注入）。未设置时使用
`src/main/resources/application.yml` 中的默认值。

Profile：`local`（默认）/ `test` / `prod`。`prod` 启动时强制校验多项安全配置，见
[SECURITY.md](../SECURITY.md)。

标记说明：**[密钥]** = 真实部署必须替换为随机值并保密；**[生产]** = 生产环境必须显式配置。

### 核心与数据库

| 变量 | 默认值 | 说明 |
|---|---|---|
| `SERVER_PORT` | `8010` | HTTP 监听端口 |
| `SPRING_APPLICATION_NAME` | `iam` | 应用名 |
| `SPRING_PROFILES_ACTIVE` | `local` | 激活的 profile |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://127.0.0.1:15432/iam` | JDBC 连接串 **[生产]** |
| `SPRING_DATASOURCE_USERNAME` | `postgres` | 数据库用户 **[生产]** |
| `SPRING_DATASOURCE_PASSWORD` | 空 | 数据库密码 **[密钥][生产]**（prod 拒绝 `change-me` 等弱口令） |
| `FLYWAY_ENABLED` | `true` | 是否执行 Flyway 迁移 |
| `FLYWAY_LOCATIONS` | `classpath:db/migration` | 迁移脚本位置 |
| `FLYWAY_BASELINE_ON_MIGRATE` | `true` | 已有库是否 baseline |

### 邮件（激活/重置密码验证码）

| 变量 | 默认值 | 说明 |
|---|---|---|
| `MAIL_HOST` | `smtp.example.com` | SMTP 服务器 **[生产]** |
| `MAIL_PORT` | `465` | SMTP 端口 |
| `MAIL_USERNAME` | 空 | SMTP 账号 **[密钥]** |
| `MAIL_PASSWORD` | 空 | SMTP 密码/授权码 **[密钥]** |
| `MAIL_SMTP_SSL_ENABLE` | `true` | SSL（465 端口常用） |
| `MAIL_SMTP_STARTTLS_ENABLE` | `false` | STARTTLS（587 端口常用） |
| `MAIL_SMTP_STARTTLS_REQUIRED` | `false` | 强制 STARTTLS |

### JWT 与令牌

| 变量 | 默认值 | 说明 |
|---|---|---|
| `IAM_JWT_SECRET` | `iam-dev-jwt-secret-change-me-32bytes!!` | HS256 密钥（仅非生产）**[密钥]**（prod 拒绝此默认值且强制 RS256） |
| `IAM_JWT_PRIVATE_KEY_PEM` | 空 | RS256 私钥 PEM **[密钥][生产]** |
| `IAM_JWT_PUBLIC_KEY_PEM` | 空 | RS256 公钥 PEM（经 JWKS 发布）**[生产]** |
| `IAM_JWT_KEY_ID` | `iam-1` | 当前 kid |
| `IAM_JWT_PREVIOUS_PUBLIC_KEY_PEM` | 空 | 轮换期旧公钥 PEM |
| `IAM_JWT_PREVIOUS_KEY_ID` | `iam-0` | 旧 kid |
| `IAM_ISSUER` | `http://localhost:8010` | iss 声明，网关校验 **[生产]** 改为实际域名 |
| `IAM_DEFAULT_AUDIENCE` | `portal` | 默认 aud |
| `IAM_ALLOWED_AUDIENCES` | `portal,demo,ai,mcp` | aud 白名单 |
| `IAM_ACCESS_TOKEN_EXPIRE_MINUTES` | `30` | access token 有效期（分钟） |
| `IAM_REFRESH_TOKEN_EXPIRE_DAYS` | `14` | refresh token 有效期（天） |
| `IAM_REFRESH_REPLAY_GRACE_SECONDS` | `15` | 多标签页并发刷新宽限（秒），0=重放即全族吊销 |
| `IAM_SSO_STATE_TTL_MINUTES` | `10` | SSO state 有效期（分钟） |

### 内部接口密钥（introspect / forward-auth）

| 变量 | 默认值 | 说明 |
|---|---|---|
| `IAM_INTERNAL_API_KEY` | 空 | 旧版单一内部密钥 **[密钥]**（过渡兼容用） |
| `IAM_ALLOW_LEGACY_INTERNAL_API_KEY` | `true` | 是否接受旧版单一密钥；新部署建议 `false` |
| `IAM_INTERNAL_KEY_GATEWAY` | 空 | 网关专用密钥 **[密钥]**（推荐） |
| `IAM_INTERNAL_KEY_MCP` | 空 | MCP 网关密钥 **[密钥]** |
| `IAM_INTERNAL_KEY_BIZ_READ` / `IAM_INTERNAL_KEY_BIZ_WRITE` | 空 | 业务读/写密钥 **[密钥]** |
| `IAM_ALLOW_INSECURE_INTERNAL_API` | `false` | 完全放行内部口（prod 禁止，切勿开启） |
| `IAM_MCP_GATEWAY_BASE_URL` | 空 | IAM 回调 MCP 网关的地址 |
| `IAM_MCP_GATEWAY_INTERNAL_API_KEY` | 回退到 `IAM_INTERNAL_KEY_MCP` 再回退 `IAM_INTERNAL_API_KEY` | 调 MCP 网关用的密钥 |
| `IAM_MCP_GATEWAY_TIMEOUT_MS` | `5000` | 调用超时 |

### Cookie（refresh token）

| 变量 | 默认值 | 说明 |
|---|---|---|
| `IAM_COOKIE_ENABLED` | `true` | 是否签发 HttpOnly refresh cookie |
| `IAM_COOKIE_NAME` | `iam_refresh_token` | cookie 名 |
| `IAM_COOKIE_PATH` | `/` | cookie path |
| `IAM_COOKIE_SAME_SITE` | `Lax` | SameSite |
| `IAM_COOKIE_SECURE` | `false` | HTTPS 部署必须 `true` **[生产]** |
| `IAM_COOKIE_OMIT_REFRESH_BODY` | `false` | `true` 时响应体不再返回 refresh token（更严格，需前端适配） |
| `IAM_COOKIE_ALLOWED_ORIGINS` | 空 | cookie 刷新跨域时校验 Origin 的允许来源（逗号分隔） |

### 登录保护

| 变量 | 默认值 | 说明 |
|---|---|---|
| `IAM_LOGIN_MAX_FAILED_ATTEMPTS` | `5` | 单账号窗口内失败次数上限 |
| `IAM_LOGIN_WINDOW_MINUTES` | `15` | 统计窗口（分钟） |
| `IAM_LOGIN_LOCK_MINUTES` | `15` | 锁定时长（分钟） |
| `IAM_LOGIN_MAX_IP_FAILED_ATTEMPTS` | `50` | 单 IP 失败次数上限 |
| `IAM_ACCOUNT_STATUS_MAX_PER_MINUTE` | `20` | 账号状态查询限流/分钟 |
| `IAM_LOGIN_GUARD_TRUSTED_PROXIES` | `127.0.0.0/8,::1/128,172.16.0.0/12` | 可信代理 CIDR；仅在可信代理后才信 X-Forwarded-For **[生产]** 按实际代理调整 |

### OAuth 启动客户端（首次启动写入）

| 变量 | 默认值 | 说明 |
|---|---|---|
| `IAM_OAUTH_PORTAL_CLIENT_ID` | `portal-web` | 管理台 client_id |
| `IAM_OAUTH_PORTAL_REDIRECT_URIS` | `http://localhost:8011/oauth/callback` | 允许回调（逗号分隔，精确匹配） |
| `IAM_OAUTH_AI_GATEWAY_CLIENT_ID` | `ai-gateway` | AI 网关 client_id |
| `IAM_OAUTH_AI_GATEWAY_CLIENT_SECRET` | 空 | **[密钥][生产]**（prod 拒绝 `changeme-ai-gateway`） |
| `IAM_OAUTH_MCP_GATEWAY_CLIENT_ID` | `mcp-gateway` | MCP 网关 client_id |
| `IAM_OAUTH_MCP_GATEWAY_CLIENT_SECRET` | 空 | **[密钥][生产]**（prod 拒绝 `changeme-mcp-gateway`） |
| `IAM_OAUTH_DEFAULT_TENANT_CODE` | 空 | 启动客户端所属租户 |
| `IAM_OAUTH_ISSUE_REFRESH_ON_GATEWAY_EXCHANGE` | `false` | 网关换票是否也发 refresh token |

### 管理员与引导

| 变量 | 默认值 | 说明 |
|---|---|---|
| `IAM_PLATFORM_ADMIN_EMAILS` | 空 | 平台管理员邮箱（逗号分隔），首次启动引导 platform 租户与 platform.admin 角色 |
| `IAM_DEV_ADMIN_PASSWORD` | 空 | 仅非生产：为尚无密码的管理员写初始口令 **[密钥]**（prod 禁止） |
| `IAM_SYSTEM_ADMIN_USERNAME` | `iam-admin` | 系统管理员用户名 |
| `IAM_SYSTEM_ADMIN_DISPLAY_NAME` | `系统管理员` | 显示名 |
| `IAM_SYSTEM_ADMIN_EMAIL` | `admin@example.com` | 系统管理员邮箱 |
| `IAM_SYSTEM_ADMIN_PASSWORD` | 空 | 仅首次创建时读取 **[密钥]** |
| `IAM_APP_DEFAULT_ROLES_DEMO` | 空 | demo 应用首次开通默认角色（逗号分隔） |
| `IAM_USER_HARD_DELETE_ENABLED` | `false` | 测试用物理删除按钮；生产保持 `false` |

### 邮件验证码

| 变量 | 默认值 | 说明 |
|---|---|---|
| `IAM_VERIFICATION_CODE_TTL_MINUTES` | `10` | 验证码有效期（分钟） |
| `IAM_VERIFICATION_RESEND_INTERVAL_SECONDS` | `60` | 重发间隔（秒） |
| `IAM_VERIFICATION_MAIL_SUBJECT` | `[IAM] Email verification code` | 邮件标题 |

### 钉钉（DingTalk）

| 变量 | 默认值 | 说明 |
|---|---|---|
| `IAM_DINGTALK_SSO_ENABLED` | `false` | 扫码登录开关 |
| `DINGTALK_AUTHORIZE_BASE_URL` | `https://login.dingtalk.com` | 授权端点 |
| `DINGTALK_API_BASE_URL` | `https://api.dingtalk.com` | API 端点 |
| `DINGTALK_CLIENT_ID` | 空 | 钉钉应用 client id **[密钥]** |
| `DINGTALK_CLIENT_SECRET` | 空 | 钉钉应用 secret **[密钥]** |
| `IAM_DINGTALK_PUBLIC_BASE_URL` | 空 | 回调使用的公网/网关地址 |
| `IAM_DINGTALK_REDIRECT_PATH` | `/api/v1/auth/sso/dingtalk/callback` | 回调路径 |
| `IAM_DINGTALK_SUCCESS_REDIRECT_URL` / `IAM_DINGTALK_ERROR_REDIRECT_URL` | 空 | 登录成功/失败落地页 |
| `IAM_DINGTALK_DEFAULT_APP` | `demo` | 默认开通应用 |
| `IAM_DINGTALK_ORG_SYNC_ENABLED` | `false` | 组织镜像同步开关（只写 `dingtalk_*` 表） |
| `IAM_DINGTALK_ORG_SYNC_CRON` | `0 17 6 * * MON` | 同步定时（`-` 关闭） |
| `IAM_DINGTALK_ORG_SYNC_ZONE` | `Asia/Shanghai` | cron 时区 |
| `IAM_DINGTALK_ORG_SYNC_API_INTERVAL_MS` | `200` | 钉钉 API 调用间隔 |
| `IAM_DINGTALK_ORG_SYNC_RATE_LIMIT_MAX_RETRIES` / `..._BACKOFF_MS` | `3` / `1000` | 限流重试次数/初始退避 |
| `IAM_DINGTALK_ORG_SYNC_USER_PAGE_SIZE` | `100` | 用户分页大小 |
| `IAM_DINGTALK_ORG_SYNC_STALE_RUNNING_MINUTES` | `120` | 卡死任务判定（分钟） |
| `IAM_DINGTALK_ORG_SYNC_FORMAL_MAPPING_ENABLED` | `false` | 镜像映射到正式 org 表（影响数据范围，谨慎开启） |
| `IAM_DINGTALK_ORG_SYNC_FORMAL_TENANT_CODE` | `demo` | 正式映射目标租户 |
| `IAM_DINGTALK_ORG_SYNC_MANUAL_QUIET_MINUTES` | `5` | 手动触发避开整点半点前后分钟数 |

### 纷享销客（Fxiaoke）

| 变量 | 默认值 | 说明 |
|---|---|---|
| `IAM_FXIAOKE_SSO_ENABLED` | `false` | SSO 开关 |
| `FXIAOKE_BASE_URL` | `https://open.fxiaoke.com` | API 端点 |
| `FXIAOKE_APP_ID` / `FXIAOKE_APP_SECRET` / `FXIAOKE_PERMANENT_CODE` | 空 | 应用凭据 **[密钥]** |
| `IAM_FXIAOKE_PUBLIC_BASE_URL` | 空 | 回调公网地址 |
| `IAM_FXIAOKE_REDIRECT_PATH` | `/sso/fxiaoke` | 回调路径 |
| `IAM_FXIAOKE_DEFAULT_TENANT_CODE` | 空 | 默认租户 |
| `IAM_FXIAOKE_AUTO_PROVISION` | `true` | 首登自动开通 |
| `IAM_FXIAOKE_LINK_EXISTING_BY_EMAIL` | `false` | 首登按邮箱绑定已有用户（谨慎开启） |
| `IAM_FXIAOKE_DEFAULT_ROLE_CODES` / `IAM_FXIAOKE_DEFAULT_APP_CODES` | 空 | 默认角色/应用（逗号分隔） |

### 其他

| 变量 | 默认值 | 说明 |
|---|---|---|
| `IAM_EXTERNAL_ID_SYSTEMS` | `app-a` | 外部 ID 系统白名单 |
| `IAM_EXTERNAL_ID_INTERNAL_WRITABLE_SYSTEMS` | `app-a` | 允许内部接口写入的系统 |
| `SPRINGDOC_API_DOCS_PATH` / `SPRINGDOC_SWAGGER_UI_PATH` | `/v3/api-docs` / `/swagger-ui.html` | OpenAPI 路径（prod 默认禁用 swagger） |
| `LOG_CONSOLE_CHARSET` / `LOG_LEVEL_APP` / `LOG_MAPPER_LEVEL` / `LOG_LEVEL_FLYWAY` / `LOG_LEVEL_MYBATIS` | `UTF-8` / `INFO` | 日志 |

---

## Configuration Reference

All backend configuration is injected through environment variables (Spring Boot does
**not** load `.env` automatically — export in your shell, configure your IDE run
environment, or use docker compose `env_file`). Defaults come from
`src/main/resources/application.yml`.

Profiles: `local` (default) / `test` / `prod`. The `prod` profile enforces several
security checks at startup; see [SECURITY.md](../SECURITY.md).

Legend: **[secret]** = must be replaced with a random value and kept confidential in any
real deployment; **[prod]** = must be set explicitly in production.

### Core and database

| Variable | Default | Notes |
|---|---|---|
| `SERVER_PORT` | `8010` | HTTP listen port |
| `SPRING_APPLICATION_NAME` | `iam` | Application name |
| `SPRING_PROFILES_ACTIVE` | `local` | Active profile |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://127.0.0.1:15432/iam` | JDBC URL **[prod]** |
| `SPRING_DATASOURCE_USERNAME` | `postgres` | DB user **[prod]** |
| `SPRING_DATASOURCE_PASSWORD` | empty | DB password **[secret][prod]** (weak passwords like `change-me` are rejected in prod) |
| `FLYWAY_ENABLED` | `true` | Run Flyway migrations |
| `FLYWAY_LOCATIONS` | `classpath:db/migration` | Migration location |
| `FLYWAY_BASELINE_ON_MIGRATE` | `true` | Baseline existing databases |

### Mail (activation / password-reset codes)

| Variable | Default | Notes |
|---|---|---|
| `MAIL_HOST` | `smtp.example.com` | SMTP server **[prod]** |
| `MAIL_PORT` | `465` | SMTP port |
| `MAIL_USERNAME` | empty | SMTP account **[secret]** |
| `MAIL_PASSWORD` | empty | SMTP password/app key **[secret]** |
| `MAIL_SMTP_SSL_ENABLE` | `true` | SSL (typical for port 465) |
| `MAIL_SMTP_STARTTLS_ENABLE` | `false` | STARTTLS (typical for port 587) |
| `MAIL_SMTP_STARTTLS_REQUIRED` | `false` | Require STARTTLS |

### JWT and tokens

| Variable | Default | Notes |
|---|---|---|
| `IAM_JWT_SECRET` | `iam-dev-jwt-secret-change-me-32bytes!!` | HS256 secret, non-prod only **[secret]** (rejected in prod, RS256 required) |
| `IAM_JWT_PRIVATE_KEY_PEM` | empty | RS256 private key PEM **[secret][prod]** |
| `IAM_JWT_PUBLIC_KEY_PEM` | empty | RS256 public key PEM, published via JWKS **[prod]** |
| `IAM_JWT_KEY_ID` | `iam-1` | Current kid |
| `IAM_JWT_PREVIOUS_PUBLIC_KEY_PEM` | empty | Previous public key for rotation |
| `IAM_JWT_PREVIOUS_KEY_ID` | `iam-0` | Previous kid |
| `IAM_ISSUER` | `http://localhost:8010` | iss claim; gateways verify it **[prod]** set to your real origin |
| `IAM_DEFAULT_AUDIENCE` | `portal` | Default audience |
| `IAM_ALLOWED_AUDIENCES` | `portal,demo,ai,mcp` | Audience allowlist |
| `IAM_ACCESS_TOKEN_EXPIRE_MINUTES` | `30` | Access token TTL (minutes) |
| `IAM_REFRESH_TOKEN_EXPIRE_DAYS` | `14` | Refresh token TTL (days) |
| `IAM_REFRESH_REPLAY_GRACE_SECONDS` | `15` | Concurrent-tab refresh grace; 0 = any replay revokes the whole family |
| `IAM_SSO_STATE_TTL_MINUTES` | `10` | SSO state TTL (minutes) |

### Internal API keys (introspect / forward-auth)

| Variable | Default | Notes |
|---|---|---|
| `IAM_INTERNAL_API_KEY` | empty | Legacy single internal key **[secret]** (transitional) |
| `IAM_ALLOW_LEGACY_INTERNAL_API_KEY` | `true` | Accept the legacy key; recommended `false` for new deployments |
| `IAM_INTERNAL_KEY_GATEWAY` | empty | Gateway-scoped key **[secret]** (recommended) |
| `IAM_INTERNAL_KEY_MCP` | empty | MCP-scoped key **[secret]** |
| `IAM_INTERNAL_KEY_BIZ_READ` / `IAM_INTERNAL_KEY_BIZ_WRITE` | empty | Business read/write keys **[secret]** |
| `IAM_ALLOW_INSECURE_INTERNAL_API` | `false` | Disables internal auth entirely — forbidden in prod, never enable |
| `IAM_MCP_GATEWAY_BASE_URL` | empty | Where IAM reaches the MCP gateway |
| `IAM_MCP_GATEWAY_INTERNAL_API_KEY` | falls back to `IAM_INTERNAL_KEY_MCP` then `IAM_INTERNAL_API_KEY` | Key used when calling the MCP gateway |
| `IAM_MCP_GATEWAY_TIMEOUT_MS` | `5000` | Call timeout |

### Cookie (refresh token)

| Variable | Default | Notes |
|---|---|---|
| `IAM_COOKIE_ENABLED` | `true` | Issue HttpOnly refresh cookie |
| `IAM_COOKIE_NAME` | `iam_refresh_token` | Cookie name |
| `IAM_COOKIE_PATH` | `/` | Cookie path |
| `IAM_COOKIE_SAME_SITE` | `Lax` | SameSite attribute |
| `IAM_COOKIE_SECURE` | `false` | Must be `true` behind HTTPS **[prod]** |
| `IAM_COOKIE_OMIT_REFRESH_BODY` | `false` | `true` removes the refresh token from response bodies (stricter; requires frontend compatibility) |
| `IAM_COOKIE_ALLOWED_ORIGINS` | empty | Origins allowed for cross-site cookie refresh (comma-separated) |

### Login guard

| Variable | Default | Notes |
|---|---|---|
| `IAM_LOGIN_MAX_FAILED_ATTEMPTS` | `5` | Per-account failure limit in window |
| `IAM_LOGIN_WINDOW_MINUTES` | `15` | Counting window (minutes) |
| `IAM_LOGIN_LOCK_MINUTES` | `15` | Lock duration (minutes) |
| `IAM_LOGIN_MAX_IP_FAILED_ATTEMPTS` | `50` | Per-IP failure limit |
| `IAM_ACCOUNT_STATUS_MAX_PER_MINUTE` | `20` | Account-status endpoint rate limit |
| `IAM_LOGIN_GUARD_TRUSTED_PROXIES` | `127.0.0.0/8,::1/128,172.16.0.0/12` | Trusted proxy CIDRs; X-Forwarded-For is honored only behind them **[prod]** adjust to your proxies |

### OAuth bootstrap clients (seeded on first startup)

| Variable | Default | Notes |
|---|---|---|
| `IAM_OAUTH_PORTAL_CLIENT_ID` | `portal-web` | Console client_id |
| `IAM_OAUTH_PORTAL_REDIRECT_URIS` | `http://localhost:8011/oauth/callback` | Allowed redirects (comma-separated, exact match) |
| `IAM_OAUTH_AI_GATEWAY_CLIENT_ID` | `ai-gateway` | AI gateway client_id |
| `IAM_OAUTH_AI_GATEWAY_CLIENT_SECRET` | empty | **[secret][prod]** (`changeme-ai-gateway` rejected in prod) |
| `IAM_OAUTH_MCP_GATEWAY_CLIENT_ID` | `mcp-gateway` | MCP gateway client_id |
| `IAM_OAUTH_MCP_GATEWAY_CLIENT_SECRET` | empty | **[secret][prod]** (`changeme-mcp-gateway` rejected in prod) |
| `IAM_OAUTH_DEFAULT_TENANT_CODE` | empty | Tenant the bootstrap clients belong to |
| `IAM_OAUTH_ISSUE_REFRESH_ON_GATEWAY_EXCHANGE` | `false` | Whether gateway token exchange also issues refresh tokens |

### Admins and bootstrap

| Variable | Default | Notes |
|---|---|---|
| `IAM_PLATFORM_ADMIN_EMAILS` | empty | Platform admin emails (comma-separated); bootstraps the platform tenant and platform.admin role |
| `IAM_DEV_ADMIN_PASSWORD` | empty | Non-prod only: initial password for passwordless admins **[secret]** (forbidden in prod) |
| `IAM_SYSTEM_ADMIN_USERNAME` | `iam-admin` | System admin username |
| `IAM_SYSTEM_ADMIN_DISPLAY_NAME` | `系统管理员` | Display name |
| `IAM_SYSTEM_ADMIN_EMAIL` | `admin@example.com` | System admin email |
| `IAM_SYSTEM_ADMIN_PASSWORD` | empty | Read only at first creation **[secret]** |
| `IAM_APP_DEFAULT_ROLES_DEMO` | empty | Default roles when the demo app is first enabled (comma-separated) |
| `IAM_USER_HARD_DELETE_ENABLED` | `false` | Test-only hard-delete button; keep `false` in production |

### Email verification codes

| Variable | Default | Notes |
|---|---|---|
| `IAM_VERIFICATION_CODE_TTL_MINUTES` | `10` | Code TTL (minutes) |
| `IAM_VERIFICATION_RESEND_INTERVAL_SECONDS` | `60` | Resend interval (seconds) |
| `IAM_VERIFICATION_MAIL_SUBJECT` | `[IAM] Email verification code` | Mail subject |

### DingTalk

| Variable | Default | Notes |
|---|---|---|
| `IAM_DINGTALK_SSO_ENABLED` | `false` | QR-code login switch |
| `DINGTALK_AUTHORIZE_BASE_URL` | `https://login.dingtalk.com` | Authorization endpoint |
| `DINGTALK_API_BASE_URL` | `https://api.dingtalk.com` | API endpoint |
| `DINGTALK_CLIENT_ID` | empty | DingTalk app client id **[secret]** |
| `DINGTALK_CLIENT_SECRET` | empty | DingTalk app secret **[secret]** |
| `IAM_DINGTALK_PUBLIC_BASE_URL` | empty | Public/gateway base URL for callbacks |
| `IAM_DINGTALK_REDIRECT_PATH` | `/api/v1/auth/sso/dingtalk/callback` | Callback path |
| `IAM_DINGTALK_SUCCESS_REDIRECT_URL` / `IAM_DINGTALK_ERROR_REDIRECT_URL` | empty | Success/error landing pages |
| `IAM_DINGTALK_DEFAULT_APP` | `demo` | Default app |
| `IAM_DINGTALK_ORG_SYNC_ENABLED` | `false` | Org mirror sync switch (writes `dingtalk_*` tables only) |
| `IAM_DINGTALK_ORG_SYNC_CRON` | `0 17 6 * * MON` | Sync schedule (`-` disables) |
| `IAM_DINGTALK_ORG_SYNC_ZONE` | `Asia/Shanghai` | Cron timezone |
| `IAM_DINGTALK_ORG_SYNC_API_INTERVAL_MS` | `200` | Interval between DingTalk API calls |
| `IAM_DINGTALK_ORG_SYNC_RATE_LIMIT_MAX_RETRIES` / `..._BACKOFF_MS` | `3` / `1000` | Rate-limit retries / initial backoff |
| `IAM_DINGTALK_ORG_SYNC_USER_PAGE_SIZE` | `100` | User page size |
| `IAM_DINGTALK_ORG_SYNC_STALE_RUNNING_MINUTES` | `120` | Stuck-job detection (minutes) |
| `IAM_DINGTALK_ORG_SYNC_FORMAL_MAPPING_ENABLED` | `false` | Map mirror into real org tables (affects data scope; enable with care) |
| `IAM_DINGTALK_ORG_SYNC_FORMAL_TENANT_CODE` | `demo` | Tenant for formal mapping |
| `IAM_DINGTALK_ORG_SYNC_MANUAL_QUIET_MINUTES` | `5` | Quiet minutes around half/full hours for manual triggers |

### Fxiaoke

| Variable | Default | Notes |
|---|---|---|
| `IAM_FXIAOKE_SSO_ENABLED` | `false` | SSO switch |
| `FXIAOKE_BASE_URL` | `https://open.fxiaoke.com` | API endpoint |
| `FXIAOKE_APP_ID` / `FXIAOKE_APP_SECRET` / `FXIAOKE_PERMANENT_CODE` | empty | App credentials **[secret]** |
| `IAM_FXIAOKE_PUBLIC_BASE_URL` | empty | Public callback base URL |
| `IAM_FXIAOKE_REDIRECT_PATH` | `/sso/fxiaoke` | Callback path |
| `IAM_FXIAOKE_DEFAULT_TENANT_CODE` | empty | Default tenant |
| `IAM_FXIAOKE_AUTO_PROVISION` | `true` | Auto-provision on first login |
| `IAM_FXIAOKE_LINK_EXISTING_BY_EMAIL` | `false` | Link existing users by email on first login (enable with care) |
| `IAM_FXIAOKE_DEFAULT_ROLE_CODES` / `IAM_FXIAOKE_DEFAULT_APP_CODES` | empty | Default roles/apps (comma-separated) |

### Miscellaneous

| Variable | Default | Notes |
|---|---|---|
| `IAM_EXTERNAL_ID_SYSTEMS` | `app-a` | External-ID system allowlist |
| `IAM_EXTERNAL_ID_INTERNAL_WRITABLE_SYSTEMS` | `app-a` | Systems writable via internal APIs |
| `SPRINGDOC_API_DOCS_PATH` / `SPRINGDOC_SWAGGER_UI_PATH` | `/v3/api-docs` / `/swagger-ui.html` | OpenAPI paths (swagger is disabled in the prod profile) |
| `LOG_CONSOLE_CHARSET` / `LOG_LEVEL_APP` / `LOG_MAPPER_LEVEL` / `LOG_LEVEL_FLYWAY` / `LOG_LEVEL_MYBATIS` | `UTF-8` / `INFO` | Logging |
