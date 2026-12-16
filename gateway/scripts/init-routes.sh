#!/bin/sh
# 幂等写入 APISIX 路由。Admin Key 必须与 apisix/config.yaml 一致。
set -eu
ADMIN="${APISIX_ADMIN:-http://apisix:9180}"
KEY="${APISIX_ADMIN_KEY:-changeme-apisix-admin}"
IAM_FA="${IAM_FORWARD_AUTH:-http://host.docker.internal:8010/api/v1/internal/forward-auth}"
IAM_UPSTREAM="${IAM_UPSTREAM:-http://host.docker.internal:8010}"
LITELLM="${LITELLM_UPSTREAM:-http://litellm:4000}"
LITELLM_KEY="${LITELLM_MASTER_KEY:-sk-litellm-local}"
MCP="${MCP_UPSTREAM:-http://host.docker.internal:8092}"
DIFY="${DIFY_UPSTREAM:-http://host.docker.internal:8091}"
DEMO="${DEMO_UPSTREAM:-http://host.docker.internal:8080}"
# 熔断档，不是产品配额。chat / workflow / mcp / auth 各自独立限流。
CHAT_LIMIT_COUNT="${CHAT_LIMIT_COUNT:-300}"
CHAT_LIMIT_WINDOW="${CHAT_LIMIT_WINDOW:-60}"
WORKFLOW_LIMIT_COUNT="${WORKFLOW_LIMIT_COUNT:-30}"
WORKFLOW_LIMIT_WINDOW="${WORKFLOW_LIMIT_WINDOW:-60}"
MCP_LIMIT_COUNT="${MCP_LIMIT_COUNT:-120}"
MCP_LIMIT_WINDOW="${MCP_LIMIT_WINDOW:-60}"
AUTH_LIMIT_COUNT="${AUTH_LIMIT_COUNT:-30}"
AUTH_LIMIT_WINDOW="${AUTH_LIMIT_WINDOW:-60}"
CORS_ALLOW_ORIGINS="${CORS_ALLOW_ORIGINS:-*}"
RATE_LIMIT_POLICY="${RATE_LIMIT_POLICY:-local}"
RATE_LIMIT_REDIS_HOST="${RATE_LIMIT_REDIS_HOST:-}"
RATE_LIMIT_REDIS_PORT="${RATE_LIMIT_REDIS_PORT:-6379}"
RATE_LIMIT_REDIS_PASSWORD="${RATE_LIMIT_REDIS_PASSWORD:-}"

require_int() {
  case "$2" in
    ''|*[!0-9]*) echo "invalid $1=$2" >&2; exit 1 ;;
  esac
}
require_int CHAT_LIMIT_COUNT "$CHAT_LIMIT_COUNT"
require_int CHAT_LIMIT_WINDOW "$CHAT_LIMIT_WINDOW"
require_int WORKFLOW_LIMIT_COUNT "$WORKFLOW_LIMIT_COUNT"
require_int WORKFLOW_LIMIT_WINDOW "$WORKFLOW_LIMIT_WINDOW"
require_int MCP_LIMIT_COUNT "$MCP_LIMIT_COUNT"
require_int MCP_LIMIT_WINDOW "$MCP_LIMIT_WINDOW"
require_int AUTH_LIMIT_COUNT "$AUTH_LIMIT_COUNT"
require_int AUTH_LIMIT_WINDOW "$AUTH_LIMIT_WINDOW"

if [ "${RATE_LIMIT_POLICY}" = "redis" ] && [ "${KEY}" = "changeme-apisix-admin" ]; then
  echo "ERROR: RATE_LIMIT_POLICY=redis 时禁止使用默认 APISIX_ADMIN_KEY=changeme-apisix-admin" >&2
  exit 1
fi
if [ "${KEY}" = "changeme-apisix-admin" ]; then
  echo "WARN: APISIX_ADMIN_KEY is using the default value; rotate it before any shared/prod deployment" >&2
fi
if [ "${CORS_ALLOW_ORIGINS}" = "*" ]; then
  echo "WARN: CORS_ALLOW_ORIGINS=* sets allow_credential=false; set explicit console origins for cross-origin cookie refresh" >&2
fi

node_from_url() {
  echo "$1" | sed -e 's|^https://||' -e 's|^http://||' -e 's|/.*$||'
}

LITELLM_NODE="$(node_from_url "$LITELLM")"
MCP_NODE="$(node_from_url "$MCP")"
DIFY_NODE="$(node_from_url "$DIFY")"
IAM_NODE="$(node_from_url "$IAM_UPSTREAM")"
DEMO_NODE="$(node_from_url "$DEMO")"

# 先清掉客户端伪造的身份头（APISIX #11738：鉴权服务没返回的头会原样留下），再注入分域内部密钥（兼容旧 IAM_INTERNAL_API_KEY）。
PRE_FN='return function(conf, ctx) ngx.req.clear_header([[X-Tenant-Id]]); ngx.req.clear_header([[X-User-Id]]); ngx.req.clear_header([[X-Agent-Id]]); ngx.req.clear_header([[X-Agent-Code]]); ngx.req.clear_header([[X-Delegation-Mode]]); ngx.req.clear_header([[X-IAM-Actor]]); ngx.req.clear_header([[X-IAM-Jti]]); ngx.req.clear_header([[X-IAM-Aud]]); ngx.req.clear_header([[X-IAM-Scope]]); ngx.req.clear_header([[X-IAM-AMR]]); ngx.req.clear_header([[X-LiteLLM-User]]); ngx.req.clear_header([[x-litellm-end-user-id]]); ngx.req.clear_header([[x-litellm-customer-id]]); local k=os.getenv([[IAM_INTERNAL_KEY_GATEWAY]]); if not k or k==[[]] then k=os.getenv([[IAM_INTERNAL_API_KEY]]) end; if k and k~=[[]] then ngx.req.set_header([[X-Internal-Api-Key]], k) end end'
# forward-auth 在 access（2002），proxy-rewrite 在 rewrite（1008）会先把 Authorization 换成 LiteLLM 钥，IAM 收到假票变 401。
# 改在 access 且优先级低于 forward-auth 的 serverless-post-function 里替换。
POST_FN='return function(conf, ctx) ngx.req.set_header([[Authorization]], [[Bearer '"${LITELLM_KEY}"']]) end'
DIFY_KEY="${DIFY_API_KEY:-}"
if [ -n "${DIFY_KEY}" ]; then
  POST_WF='return function(conf, ctx) ngx.req.set_header([[Authorization]], [[Bearer '"${DIFY_KEY}"']]) end'
else
  # 没有 工作流 服务钥就摘掉客户端 Bearer，避免 JWT / sk_live_ 进 工作流 日志。
  POST_WF='return function(conf, ctx) ngx.req.clear_header([[Authorization]]) end'
fi

if [ "${CORS_ALLOW_ORIGINS}" = "*" ]; then
  CORS_CRED="false"
else
  CORS_CRED="true"
fi
CORS="{\"allow_origins\":\"${CORS_ALLOW_ORIGINS}\",\"allow_methods\":\"GET,POST,PUT,PATCH,DELETE,OPTIONS\",\"allow_headers\":\"Authorization,Content-Type,X-Request-Id,Accept,Cache-Control,Last-Event-ID,Mcp-Protocol-Version,Mcp-Session-Id,X-Stainless-OS,X-Stainless-Arch,X-Stainless-Runtime,X-Stainless-Runtime-Version,X-Stainless-Package-Version,X-Stainless-Lang,X-Stainless-Async\",\"expose_headers\":\"Mcp-Session-Id,X-Request-Id\",\"allow_credential\":${CORS_CRED},\"max_age\":3600}"
REQ_ID='{"header_name":"X-Request-Id","include_in_response":true,"algorithm":"uuid"}'
FA_HEADERS='["Authorization","X-Internal-Api-Key","X-Request-Id"]'

limit_json() {
  cnt="$1"
  win="$2"
  key_type="$3"
  key_expr="$4"
  msg="$5"
  if [ "${RATE_LIMIT_POLICY}" = "redis" ] && [ -n "${RATE_LIMIT_REDIS_HOST}" ]; then
    pw=""
    if [ -n "${RATE_LIMIT_REDIS_PASSWORD}" ]; then
      pw=",\"redis_password\":\"${RATE_LIMIT_REDIS_PASSWORD}\""
    fi
    echo "{\"count\":${cnt},\"time_window\":${win},\"key_type\":\"${key_type}\",\"key\":\"${key_expr}\",\"rejected_code\":429,\"rejected_msg\":\"${msg}\",\"policy\":\"redis\",\"redis_host\":\"${RATE_LIMIT_REDIS_HOST}\",\"redis_port\":${RATE_LIMIT_REDIS_PORT}${pw}}"
  else
    echo "{\"count\":${cnt},\"time_window\":${win},\"key_type\":\"${key_type}\",\"key\":\"${key_expr}\",\"rejected_code\":429,\"rejected_msg\":\"${msg}\",\"policy\":\"local\"}"
  fi
}

LIMIT_CHAT="$(limit_json "$CHAT_LIMIT_COUNT" "$CHAT_LIMIT_WINDOW" "var" "http_x_tenant_id" "tenant rate limit exceeded")"
LIMIT_WF="$(limit_json "$WORKFLOW_LIMIT_COUNT" "$WORKFLOW_LIMIT_WINDOW" "var" "http_x_tenant_id" "tenant rate limit exceeded")"
LIMIT_MCP="$(limit_json "$MCP_LIMIT_COUNT" "$MCP_LIMIT_WINDOW" "var" "http_x_tenant_id" "mcp rate limit exceeded")"
LIMIT_AUTH="$(limit_json "$AUTH_LIMIT_COUNT" "$AUTH_LIMIT_WINDOW" "var" "remote_addr" "too many auth requests")"

echo "waiting for APISIX admin..."
i=0
until curl -sf -H "X-API-KEY: ${KEY}" "${ADMIN}/apisix/admin/routes" >/dev/null; do
  i=$((i + 1))
  if [ "$i" -gt 40 ]; then
    echo "APISIX admin not ready" >&2
    exit 1
  fi
  sleep 2
done

put() {
  id="$1"
  body="$2"
  curl -sf -X PUT "${ADMIN}/apisix/admin/routes/${id}" \
    -H "X-API-KEY: ${KEY}" \
    -H "Content-Type: application/json" \
    -d "${body}" >/dev/null
  echo "route ${id} ok"
}

# LiteLLM 官方租户头是 x-litellm-end-user-id / x-litellm-customer-id。
# 强制校验 audience=ai 且 scope=ai.chat，避免仅限 workflow 的凭证越权调模型对话。
put ai-chat "$(cat <<EOF
{
  "name": "ai-chat",
  "uri": "/v1/chat/completions",
  "methods": ["POST", "OPTIONS"],
  "plugins": {
    "cors": ${CORS},
    "request-id": ${REQ_ID},
    "serverless-pre-function": {
      "phase": "rewrite",
      "functions": ["${PRE_FN}"]
    },
    "forward-auth": {
      "uri": "${IAM_FA}?audience=ai&scope=ai.chat",
      "ssl_verify": false,
      "request_headers": ${FA_HEADERS},
      "upstream_headers": [
        "X-Tenant-Id", "X-User-Id", "X-Agent-Id", "X-Agent-Code", "X-Delegation-Mode",
        "X-IAM-Actor", "X-IAM-Jti", "X-IAM-Aud", "X-IAM-Scope", "X-IAM-AMR",
        "X-LiteLLM-User", "x-litellm-end-user-id", "x-litellm-customer-id"
      ]
    },
    "limit-count": ${LIMIT_CHAT},
    "serverless-post-function": {
      "phase": "access",
      "functions": ["${POST_FN}"]
    }
  },
  "upstream": {
    "type": "roundrobin",
    "scheme": "http",
    "nodes": { "${LITELLM_NODE}": 1 },
    "timeout": { "connect": 6, "send": 60, "read": 120 }
  }
}
EOF
)"

put ai-workflow "$(cat <<EOF
{
  "name": "ai-workflow",
  "uri": "/v1/workflows/invoke",
  "methods": ["POST", "OPTIONS"],
  "plugins": {
    "cors": ${CORS},
    "request-id": ${REQ_ID},
    "serverless-pre-function": {
      "phase": "rewrite",
      "functions": ["${PRE_FN}"]
    },
    "forward-auth": {
      "uri": "${IAM_FA}?audience=ai&scope=ai.workflow.invoke",
      "ssl_verify": false,
      "request_headers": ${FA_HEADERS},
      "upstream_headers": [
        "X-Tenant-Id", "X-User-Id", "X-Agent-Id", "X-Agent-Code", "X-Delegation-Mode",
        "X-IAM-Actor", "X-IAM-Jti", "X-IAM-Aud", "X-IAM-Scope", "X-IAM-AMR"
      ]
    },
    "limit-count": ${LIMIT_WF},
    "serverless-post-function": {
      "phase": "access",
      "functions": ["${POST_WF}"]
    }
  },
  "upstream": {
    "type": "roundrobin",
    "scheme": "http",
    "nodes": { "${DIFY_NODE}": 1 },
    "timeout": { "connect": 6, "send": 60, "read": 120 }
  }
}
EOF
)"

put mcp "$(cat <<EOF
{
  "name": "mcp",
  "uri": "/mcp",
  "methods": ["GET", "POST", "OPTIONS"],
  "plugins": {
    "cors": ${CORS},
    "request-id": ${REQ_ID},
    "serverless-pre-function": {
      "phase": "rewrite",
      "functions": ["${PRE_FN}"]
    },
    "forward-auth": {
      "uri": "${IAM_FA}?audience=mcp",
      "ssl_verify": false,
      "request_headers": ${FA_HEADERS},
      "upstream_headers": ["X-Tenant-Id", "X-User-Id", "X-Agent-Id", "X-Agent-Code", "X-Delegation-Mode", "X-IAM-Actor", "X-IAM-Jti", "X-IAM-Aud", "X-IAM-Scope", "X-IAM-AMR"]
    },
    "limit-count": ${LIMIT_MCP}
  },
  "upstream": {
    "type": "roundrobin",
    "scheme": "http",
    "nodes": { "${MCP_NODE}": 1 },
    "timeout": { "connect": 6, "send": 60, "read": 3600 }
  }
}
EOF
)"

put mcp-sse "$(cat <<EOF
{
  "name": "mcp-sse",
  "uri": "/sse",
  "methods": ["GET", "OPTIONS"],
  "plugins": {
    "cors": ${CORS},
    "request-id": ${REQ_ID},
    "serverless-pre-function": {
      "phase": "rewrite",
      "functions": ["${PRE_FN}"]
    },
    "forward-auth": {
      "uri": "${IAM_FA}?audience=mcp",
      "ssl_verify": false,
      "request_headers": ${FA_HEADERS},
      "upstream_headers": ["X-Tenant-Id", "X-User-Id", "X-Agent-Id", "X-Agent-Code", "X-Delegation-Mode", "X-IAM-Actor", "X-IAM-Jti", "X-IAM-Aud", "X-IAM-Scope", "X-IAM-AMR"]
    },
    "limit-count": ${LIMIT_MCP}
  },
  "upstream": {
    "type": "roundrobin",
    "scheme": "http",
    "nodes": { "${MCP_NODE}": 1 },
    "timeout": { "connect": 6, "send": 60, "read": 3600 }
  }
}
EOF
)"

# 敏感认证入口（登录 / 账号状态枚举 / 激活 / 重置密码）独立按 IP 限流防爆破。
put iam-auth-sensitive "$(cat <<EOF
{
  "name": "iam-auth-sensitive",
  "uris": [
    "/api/v1/auth/login",
    "/api/v1/auth/account-status",
    "/api/v1/auth/activation/*",
    "/api/v1/auth/password-reset/*",
    "/iam/api/v1/auth/login",
    "/iam/api/v1/auth/account-status",
    "/iam/api/v1/auth/activation/*",
    "/iam/api/v1/auth/password-reset/*"
  ],
  "priority": 150,
  "methods": ["POST", "OPTIONS"],
  "plugins": {
    "cors": ${CORS},
    "request-id": ${REQ_ID},
    "proxy-rewrite": {
      "regex_uri": ["^/iam(/api/.*)", "\$1"]
    },
    "limit-count": ${LIMIT_AUTH}
  },
  "upstream": {
    "type": "roundrobin",
    "scheme": "http",
    "nodes": { "${IAM_NODE}": 1 },
    "timeout": { "connect": 6, "send": 60, "read": 120 }
  }
}
EOF
)"

# IAM 登录 API 经统一网关暴露；登录接口自身不做 forward-auth。
put iam-auth "$(cat <<EOF
{
  "name": "iam-auth",
  "uri": "/api/v1/auth/*",
  "methods": ["GET", "POST", "OPTIONS"],
  "plugins": {
    "cors": ${CORS},
    "request-id": ${REQ_ID}
  },
  "upstream": {
    "type": "roundrobin",
    "scheme": "http",
    "nodes": { "${IAM_NODE}": 1 },
    "timeout": { "connect": 6, "send": 60, "read": 120 }
  }
}
EOF
)"

# Example app behind /demo. The gateway strips the prefix and forwards the rest.
put demo-public "$(cat <<EOF
{
  "name": "demo-public",
  "uris": ["/demo", "/demo/*"],
  "priority": 100,
  "methods": ["GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"],
  "plugins": {
    "cors": ${CORS},
    "request-id": ${REQ_ID},
    "proxy-rewrite": {
      "regex_uri": ["^/demo/?(.*)", "/\$1"]
    }
  },
  "upstream": {
    "type": "roundrobin",
    "scheme": "http",
    "nodes": { "${DEMO_NODE}": 1 },
    "timeout": { "connect": 6, "send": 60, "read": 120 }
  }
}
EOF
)"

# IAM 管理台挂在 /iam 下（前端用 VITE_BASE=/iam/ 打包）。转发时去掉 /iam，IAM 后端路径不变。
# 管理台接口由 IAM 自己校验 Bearer，不挂 forward-auth，也不注入内部密钥。
put iam-console "$(cat <<EOF
{
  "name": "iam-console",
  "uris": ["/iam", "/iam/*"],
  "priority": 100,
  "methods": ["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"],
  "plugins": {
    "cors": ${CORS},
    "request-id": ${REQ_ID},
    "proxy-rewrite": {
      "regex_uri": ["^/iam/?(.*)", "/\$1"]
    }
  },
  "upstream": {
    "type": "roundrobin",
    "scheme": "http",
    "nodes": { "${IAM_NODE}": 1 },
    "timeout": { "connect": 6, "send": 60, "read": 120 }
  }
}
EOF
)"

# 内部接口、actuator 只给内网服务直连，不经 /iam 对外暴露。
put iam-console-deny "$(cat <<EOF
{
  "name": "iam-console-deny",
  "uris": ["/iam/api/v1/internal/*", "/iam/actuator", "/iam/actuator/*"],
  "priority": 200,
  "plugins": {
    "mocking": {
      "content_type": "text/plain; charset=utf-8",
      "response_status": 404,
      "response_example": "Not Found"
    }
  },
  "upstream": {
    "type": "roundrobin",
    "scheme": "http",
    "nodes": { "127.0.0.1:1": 1 }
  }
}
EOF
)"

# Example app API. The client sends Authorization: Bearer <JWT> (aud=demo).
# The gateway checks the token, injects identity headers, and forwards the original JWT.
put demo-api "$(cat <<EOF
{
  "name": "demo-api",
  "uri": "/demo-api/*",
  "methods": ["GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"],
  "plugins": {
    "cors": ${CORS},
    "request-id": ${REQ_ID},
    "serverless-pre-function": {
      "phase": "rewrite",
      "functions": ["${PRE_FN}"]
    },
    "forward-auth": {
      "uri": "${IAM_FA}?audience=demo&app=demo",
      "ssl_verify": false,
      "request_headers": ${FA_HEADERS},
      "upstream_headers": [
        "X-Tenant-Id", "X-User-Id", "X-Agent-Id", "X-Agent-Code", "X-Delegation-Mode",
        "X-IAM-Actor", "X-IAM-Jti", "X-IAM-Aud", "X-IAM-Scope", "X-IAM-AMR"
      ]
    }
  },
  "upstream": {
    "type": "roundrobin",
    "scheme": "http",
    "nodes": { "${DEMO_NODE}": 1 },
    "timeout": { "connect": 6, "send": 60, "read": 310 }
  }
}
EOF
)"

echo "apisix routes initialized"
