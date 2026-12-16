# Security Policy

[中文](#安全策略) | [English](#security-policy-1)

## 安全策略

### 支持版本

本项目尚未发布 1.0。安全修复只应用到 `main` 分支最新代码，不提供历史版本 backport。
建议在部署前固定到具体 commit，升级前 review 变更。

| 版本 | 支持状态 |
|---|---|
| `main` 最新 | 支持 |
| 任何历史 commit / tag | 不保证 |

### 报告漏洞

**请不要为安全漏洞开公开 issue。**

请使用 GitHub 的私密漏洞报告渠道：打开本仓库的 **Security** 标签页，选择
**Report a vulnerability**（GitHub Security Advisories）。

报告中请尽量包含：

- 受影响的版本或 commit；
- 复现所需的配置（profile、环境变量开关，隐去真实密钥）；
- 影响评估与复现步骤或 PoC；
- 你期望的披露方式与时间。

我们会尽最大努力在数个工作日内确认收到（志愿者维护，无 SLA 承诺）。
如果你发现自己的密钥已经泄露：**先轮换密钥，再报告**。

### 安全模型与部署须知

- 本软件处于早期阶段（pre-1.0），生产使用请自行评估风险。
- 仓库内所有示例口令（`change-me`、`changeme-*`、`local-*`、`poc-*` 等）**仅供本地开发**，
  部署到任何可被他人访问的环境前必须全部替换。
- `prod` profile 启动时会强制校验：禁止默认 JWT 密钥、必须配置 RS256 PEM、
  禁止 `IAM_DEV_ADMIN_PASSWORD`、禁止已知弱数据库密码、禁止 `allow-insecure-internal-api`。
  但这不能替代你自己的上线检查。
- 生产环境建议：使用分域内部密钥（`IAM_INTERNAL_KEY_*`）而不是单一 `IAM_INTERNAL_API_KEY`；
  HTTPS 下设置 `IAM_COOKIE_SECURE=true`；不要将后端 8010 端口直接暴露公网，
  推荐拓扑为「公网 → 反向代理/网关 → IAM」。
- `gateway/` 下的 APISIX + LiteLLM 编排是**演示用途**：etcd 未启用认证，
  APISIX admin key 有默认值。不要原样用于生产。
- 配置项详情见 [docs/configuration.md](docs/configuration.md)。

---

## Security Policy (English)

### Supported Versions

This project is pre-1.0. Security fixes are applied to the latest `main` branch only;
no backports are provided. Pin to a specific commit when deploying, and review changes
before upgrading.

| Version | Supported |
|---|---|
| latest `main` | yes |
| any historical commit / tag | best effort, not guaranteed |

### Reporting a Vulnerability

**Please do not open public issues for security vulnerabilities.**

Use GitHub's private vulnerability reporting: open the repository's **Security** tab and
choose **Report a vulnerability** (GitHub Security Advisories).

Please include, where possible:

- the affected version or commit;
- the configuration required to reproduce (profile, env flags — redact real secrets);
- an impact assessment, reproduction steps, or a PoC;
- your preferred disclosure timeline.

We will do our best to acknowledge reports within a few business days
(volunteer-maintained, no SLA). If you believe a secret has already leaked:
**rotate the secret first, then report**.

### Security Model and Deployment Notes

- This software is in an early stage (pre-1.0); evaluate the risk before production use.
- All example credentials in this repository (`change-me`, `changeme-*`, `local-*`,
  `poc-*`, …) are **for local development only** and must be replaced before deploying
  anywhere reachable by others.
- The `prod` profile enforces several checks at startup: the default JWT secret is
  rejected, RS256 PEM keys are required, `IAM_DEV_ADMIN_PASSWORD` is forbidden, known
  weak database passwords are rejected, and `allow-insecure-internal-api` is forbidden.
  These checks do not replace your own deployment review.
- For production: prefer scoped internal keys (`IAM_INTERNAL_KEY_*`) over the single
  legacy `IAM_INTERNAL_API_KEY`; set `IAM_COOKIE_SECURE=true` behind HTTPS; do not expose
  port 8010 directly to the internet — the recommended topology is
  "internet → reverse proxy/gateway → IAM".
- The APISIX + LiteLLM compose under `gateway/` is a **demo**: etcd has no authentication
  and the APISIX admin key has a default value. Do not use it as-is in production.
- See [docs/configuration.md](docs/configuration.md) for the full configuration reference.
