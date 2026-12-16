#!/bin/sh
# 本地 PoC：IAM 验票 → APISIX → LiteLLM(mock) / MCP。不调用真实模型供应商。
set -u

DEMO_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
GATEWAY_DIR="$(CDPATH= cd -- "${DEMO_DIR}/.." && pwd)"
IAM_DIR="$(CDPATH= cd -- "${GATEWAY_DIR}/.." && pwd)"
MCP_DIR="${IAM_DIR}/mcp-gateway"
RUN_DIR="${DEMO_DIR}/.run"
mkdir -p "${RUN_DIR}"

IAM_URL="${IAM_URL:-http://127.0.0.1:8010}"
GW_URL="${GW_URL:-http://127.0.0.1:4000}"
ADMIN_EMAIL="${IAM_POC_EMAIL:-poc-admin@localhost}"
ADMIN_PASSWORD="${IAM_DEV_ADMIN_PASSWORD:-PocAdmin123}"
INTERNAL_KEY="${IAM_INTERNAL_API_KEY:-poc-internal-key}"
JWT_SECRET="${IAM_JWT_SECRET:-iam-dev-jwt-secret-change-me-32bytes!!}"
TENANT_CODE="${IAM_POC_TENANT:-poc}"
PG_PORT="${IAM_POC_PG_PORT:-25432}"
DATABASE_URL="jdbc:postgresql://127.0.0.1:${PG_PORT}/iam"
DATABASE_PASSWORD="${DATABASE_PASSWORD:-changeme}"

PASS=0
FAIL=0
AI_KEY=""
MCP_KEY=""
WF_KEY=""
REV_KEY=""
REV_KEY_ID=""
B_KEY=""
PORTAL_TOKEN=""

log() { printf '%s\n' "$*"; }
ok() { PASS=$((PASS + 1)); log "  PASS  $*"; }
bad() { FAIL=$((FAIL + 1)); log "  FAIL  $*"; }

need() {
  if ! command -v "$1" >/dev/null 2>&1; then
    log "缺少命令: $1"
    exit 1
  fi
}

json() {
  python3 -c "$1" 
}

wait_http() {
  url="$1"
  n="${2:-60}"
  i=0
  while [ "$i" -lt "$n" ]; do
    if curl -sf "$url" >/dev/null 2>&1; then
      return 0
    fi
    i=$((i + 1))
    sleep 2
  done
  return 1
}

iam_post() {
  path="$1"
  body="$2"
  token="${3:-}"
  if [ -n "$token" ]; then
    curl -sS -w "\n%{http_code}" -X POST "${IAM_URL}${path}" \
      -H "Authorization: Bearer ${token}" \
      -H "Content-Type: application/json" \
      -d "${body}"
  else
    curl -sS -w "\n%{http_code}" -X POST "${IAM_URL}${path}" \
      -H "Content-Type: application/json" \
      -d "${body}"
  fi
}

iam_get() {
  path="$1"
  token="$2"
  curl -sS -w "\n%{http_code}" "${IAM_URL}${path}" \
    -H "Authorization: Bearer ${token}"
}

split_body_code() {
  file="$1"
  awk 'NR>1{print prev} {prev=$0} END{printf "CODE=%s\n", prev}' "$file" | sed '$d' > "${file}.body"
  tail -n 1 "$file" | awk '{print}' > "${file}.code"
}

expect_status() {
  name="$1"
  got="$2"
  want="$3"
  if [ "$got" = "$want" ]; then
    ok "${name} HTTP ${got}"
  else
    bad "${name} HTTP ${got} (期望 ${want})"
  fi
}

need curl
need python3
need docker

log "== 1. Postgres / IAM =="
# 不用业务仓常用的 15432，避免与示例应用等容器抢端口。
docker compose -f "${DEMO_DIR}/iam-postgres.yml" up -d
i=0
while [ "$i" -lt 40 ]; do
  if docker exec demo-iam-poc-db pg_isready -U postgres -d iam >/dev/null 2>&1; then
    break
  fi
  i=$((i + 1))
  sleep 1
done
if ! docker exec demo-iam-poc-db pg_isready -U postgres -d iam >/dev/null 2>&1; then
  log "PoC Postgres :${PG_PORT} 未就绪"
  exit 1
fi

# 本地未配 SMTP 时 /actuator/health 可能 503，改探 OIDC 发现文档。
if ! curl -sf "${IAM_URL}/.well-known/openid-configuration" >/dev/null 2>&1; then
  log "启动 IAM :8010（DATABASE ${PG_PORT}）"
  (
    cd "${IAM_DIR}"
    SERVER_PORT=8010 \
    IAM_ISSUER="http://localhost:8010" \
    SPRING_DATASOURCE_URL="${DATABASE_URL}" \
    SPRING_DATASOURCE_USERNAME=postgres \
    SPRING_DATASOURCE_PASSWORD="${DATABASE_PASSWORD}" \
    IAM_PLATFORM_ADMIN_EMAILS="${ADMIN_EMAIL}" \
    IAM_DEV_ADMIN_PASSWORD="${ADMIN_PASSWORD}" \
    IAM_INTERNAL_API_KEY="${INTERNAL_KEY}" \
    IAM_JWT_SECRET="${JWT_SECRET}" \
    SPRING_PROFILES_ACTIVE=local \
    nohup ./mvnw -q spring-boot:run > "${RUN_DIR}/iam.log" 2>&1 &
    echo $! > "${RUN_DIR}/iam.pid"
  )
  if ! wait_http "${IAM_URL}/.well-known/openid-configuration" 120; then
    log "IAM 未就绪，见 ${RUN_DIR}/iam.log"
    exit 1
  fi
else
  log "IAM 已在运行"
fi

login="$(iam_post /api/v1/auth/login "{\"email\":\"${ADMIN_EMAIL}\",\"password\":\"${ADMIN_PASSWORD}\"}")"
login_code="$(printf '%s\n' "$login" | tail -n 1)"
login_body="$(printf '%s\n' "$login" | sed '$d')"
if [ "$login_code" != "200" ]; then
  log "登录失败 HTTP ${login_code}: ${login_body}"
  log "若管理员已存在但无密码，请带 IAM_DEV_ADMIN_PASSWORD=${ADMIN_PASSWORD} 重启 IAM。"
  exit 1
fi
PORTAL_TOKEN="$(printf '%s' "$login_body" | python3 -c 'import json,sys; print(json.load(sys.stdin)["data"]["accessToken"])')"
log "已登录 ${ADMIN_EMAIL}"

log "== 2. 租户与 Agent Key =="
tenants="$(iam_get /api/v1/tenants "${PORTAL_TOKEN}")"
tenants_body="$(printf '%s\n' "$tenants" | sed '$d')"
TENANT_ID="$(printf '%s' "$tenants_body" | python3 -c "
import json,sys
code='${TENANT_CODE}'
rows=json.load(sys.stdin).get('data') or []
for r in rows:
    if r.get('code')==code:
        print(r['id']); break
")"
if [ -z "$TENANT_ID" ]; then
  created="$(iam_post /api/v1/tenants "{\"code\":\"${TENANT_CODE}\",\"name\":\"PoC Tenant\"}" "${PORTAL_TOKEN}")"
  created_body="$(printf '%s\n' "$created" | sed '$d')"
  TENANT_ID="$(printf '%s' "$created_body" | python3 -c 'import json,sys; print(json.load(sys.stdin)["data"]["id"])')"
fi
log "tenant ${TENANT_CODE} = ${TENANT_ID}"

ensure_app() {
  code="$1"
  name="$2"
  prefix="$3"
  apps="$(iam_get "/api/v1/tenants/${TENANT_ID}/apps" "${PORTAL_TOKEN}")"
  apps_body="$(printf '%s\n' "$apps" | sed '$d')"
  found="$(printf '%s' "$apps_body" | python3 -c "
import json,sys
code='${code}'
rows=json.load(sys.stdin).get('data') or []
print('yes' if any(r.get('code')==code for r in rows) else 'no')
")"
  if [ "$found" = "no" ]; then
    iam_post "/api/v1/tenants/${TENANT_ID}/apps" \
      "{\"code\":\"${code}\",\"name\":\"${name}\",\"permissionPrefix\":\"${prefix}\"}" \
      "${PORTAL_TOKEN}" >/dev/null
  fi
}
ensure_app demo "Demo" demo

stamp="$(date +%s)"
ai_resp="$(iam_post "/api/v1/tenants/${TENANT_ID}/agent-keys" \
  "{\"name\":\"poc-ai-${stamp}\",\"audience\":\"ai\",\"scopes\":[\"ai.chat\"]}" \
  "${PORTAL_TOKEN}")"
ai_code="$(printf '%s\n' "$ai_resp" | tail -n 1)"
ai_body="$(printf '%s\n' "$ai_resp" | sed '$d')"
if [ "$ai_code" != "200" ]; then
  log "创建 ai Key 失败 HTTP ${ai_code}: ${ai_body}"
  exit 1
fi
AI_KEY="$(printf '%s' "$ai_body" | python3 -c 'import json,sys; print(json.load(sys.stdin)["data"]["apiKey"])')"

mcp_resp="$(iam_post "/api/v1/tenants/${TENANT_ID}/agent-keys" \
  "{\"name\":\"poc-mcp-${stamp}\",\"audience\":\"mcp\"}" \
  "${PORTAL_TOKEN}")"
mcp_code="$(printf '%s\n' "$mcp_resp" | tail -n 1)"
mcp_body="$(printf '%s\n' "$mcp_resp" | sed '$d')"
if [ "$mcp_code" != "200" ]; then
  log "创建 mcp Key 失败 HTTP ${mcp_code}: ${mcp_body}"
  exit 1
fi
MCP_KEY="$(printf '%s' "$mcp_body" | python3 -c 'import json,sys; print(json.load(sys.stdin)["data"]["apiKey"])')"
wf_resp="$(iam_post "/api/v1/tenants/${TENANT_ID}/agent-keys" \
  "{\"name\":\"poc-wf-${stamp}\",\"audience\":\"ai\",\"scopes\":[\"ai.chat\",\"ai.workflow.invoke\"]}" \
  "${PORTAL_TOKEN}")"
wf_code="$(printf '%s\n' "$wf_resp" | tail -n 1)"
wf_body="$(printf '%s\n' "$wf_resp" | sed '$d')"
if [ "$wf_code" != "200" ]; then
  log "创建 workflow Key 失败 HTTP ${wf_code}: ${wf_body}"
  exit 1
fi
WF_KEY="$(printf '%s' "$wf_body" | python3 -c 'import json,sys; print(json.load(sys.stdin)["data"]["apiKey"])')"

limited_resp="$(iam_post "/api/v1/tenants/${TENANT_ID}/agent-keys" \
  "{\"name\":\"poc-mcp-propose-${stamp}\",\"audience\":\"mcp\",\"scopes\":[\"agent.demo.propose\"]}" \
  "${PORTAL_TOKEN}")"
if [ "$(printf '%s\n' "$limited_resp" | tail -n 1)" != "200" ]; then
  log "创建 propose-only Key 失败: $limited_resp"
  exit 1
fi
MCP_LIMITED_KEY="$(printf '%s' "$(printf '%s\n' "$limited_resp" | sed '$d')" | python3 -c 'import json,sys; print(json.load(sys.stdin)["data"]["apiKey"])')"

rev_resp="$(iam_post "/api/v1/tenants/${TENANT_ID}/agent-keys" \
  "{\"name\":\"poc-rev-${stamp}\",\"audience\":\"ai\",\"scopes\":[\"ai.chat\"]}" \
  "${PORTAL_TOKEN}")"
rev_body="$(printf '%s\n' "$rev_resp" | sed '$d')"
REV_KEY="$(printf '%s' "$rev_body" | python3 -c 'import json,sys; print(json.load(sys.stdin)["data"]["apiKey"])')"
REV_KEY_ID="$(printf '%s' "$rev_body" | python3 -c 'import json,sys; print(json.load(sys.stdin)["data"]["id"])')"

tenants_b="$(iam_get /api/v1/tenants "${PORTAL_TOKEN}")"
tenants_b_body="$(printf '%s\n' "$tenants_b" | sed '$d')"
TENANT_B_ID="$(printf '%s' "$tenants_b_body" | python3 -c "
import json,sys
rows=json.load(sys.stdin).get('data') or []
for r in rows:
    if r.get('code')=='poc-b':
        print(r['id']); break
")"
if [ -z "$TENANT_B_ID" ]; then
  created_b="$(iam_post /api/v1/tenants "{\"code\":\"poc-b\",\"name\":\"PoC Tenant B\"}" "${PORTAL_TOKEN}")"
  TENANT_B_ID="$(printf '%s' "$(printf '%s\n' "$created_b" | sed '$d')" | python3 -c 'import json,sys; print(json.load(sys.stdin)["data"]["id"])')"
fi
b_resp="$(iam_post "/api/v1/tenants/${TENANT_B_ID}/agent-keys" \
  "{\"name\":\"poc-b-ai-${stamp}\",\"audience\":\"ai\",\"scopes\":[\"ai.chat\"]}" \
  "${PORTAL_TOKEN}")"
B_KEY="$(printf '%s' "$(printf '%s\n' "$b_resp" | sed '$d')" | python3 -c 'import json,sys; print(json.load(sys.stdin)["data"]["apiKey"])')"

printf '%s' "$AI_KEY" > "${RUN_DIR}/ai.key"
printf '%s' "$MCP_KEY" > "${RUN_DIR}/mcp.key"
printf '%s' "$WF_KEY" > "${RUN_DIR}/wf.key"
printf '%s' "$B_KEY" > "${RUN_DIR}/b.key"
log "已签发 ai / mcp / workflow / propose-only / 租户B / 待吊销 Key"

log "== 3. MCP :8092 =="
if [ -f "${RUN_DIR}/mcp.pid" ]; then
  kill "$(cat "${RUN_DIR}/mcp.pid")" >/dev/null 2>&1 || true
  i=0
  while [ "$i" -lt 15 ]; do
    if ! curl -sf "http://127.0.0.1:8092/actuator/health" >/dev/null 2>&1; then
      break
    fi
    i=$((i + 1))
    sleep 1
  done
fi
if ! curl -sf "http://127.0.0.1:8092/actuator/health" >/dev/null 2>&1; then
  (
    cd "${MCP_DIR}"
    IAM_INTERNAL_API_KEY="${INTERNAL_KEY}" \
    IAM_JWT_SECRET="${JWT_SECRET}" \
    IAM_ISSUER="http://localhost:8010" \
    DATABASE_URL="${DATABASE_URL}?currentSchema=mcp_gateway" \
    DATABASE_PASSWORD="${DATABASE_PASSWORD}" \
    nohup ./mvnw -q spring-boot:run > "${RUN_DIR}/mcp.log" 2>&1 &
    echo $! > "${RUN_DIR}/mcp.pid"
  )
  if ! wait_http "http://127.0.0.1:8092/actuator/health" 90; then
    log "MCP 未就绪，见 ${RUN_DIR}/mcp.log（仍继续网关对话用例）"
  fi
else
  log "MCP 已在运行（非本脚本进程）"
fi

log "== 4. APISIX + LiteLLM(mock) =="
(
  cd "${GATEWAY_DIR}"
  docker compose --env-file "${DEMO_DIR}/poc.env" \
    -f docker-compose.yml -f demo/docker-compose.poc.yml \
    up -d --force-recreate mock-llm litellm etcd apisix apisix-init
) || {
  log "docker compose 启动失败"
  exit 1
}
i=0
while [ "$i" -lt 40 ]; do
  if curl -sf http://127.0.0.1:4000/v1/models \
      -H "Authorization: Bearer ${LITELLM_MASTER_KEY:-sk-litellm-local}" >/dev/null 2>&1; then
    break
  fi
  i=$((i + 1))
  sleep 2
done
# 路由由 apisix-init 写入；容器退出码 0 即完成
i=0
while [ "$i" -lt 40 ]; do
  if docker ps -a --filter name=demo-apisix-init --format '{{.Status}}' | grep -q 'Exited (0)'; then
    break
  fi
  if curl -s -o /dev/null -w '%{http_code}' "${GW_URL}/v1/chat/completions" | grep -qE '401|403|404|405'; then
    break
  fi
  i=$((i + 1))
  sleep 2
done

gw() {
  method="$1"
  path="$2"
  token="$3"
  body="${4:-}"
  hdr="${RUN_DIR}/last.hdr"
  if [ -n "$body" ]; then
    curl -sS -D "$hdr" -o "${RUN_DIR}/last.body" -w '%{http_code}' \
      -X "$method" "${GW_URL}${path}" \
      -H "Authorization: Bearer ${token}" \
      -H "Content-Type: application/json" \
      -d "$body"
  else
    curl -sS -D "$hdr" -o "${RUN_DIR}/last.body" -w '%{http_code}' \
      -X "$method" "${GW_URL}${path}" \
      -H "Authorization: Bearer ${token}"
  fi
}

CHAT='{"model":"gpt-4o-mini","messages":[{"role":"user","content":"ping"}]}'
MCP_LIST='{"jsonrpc":"2.0","id":1,"method":"tools/list"}'

log "== 5. 用例 =="

code="$(curl -sS -o "${RUN_DIR}/last.body" -w '%{http_code}' -X POST "${GW_URL}/v1/chat/completions" \
  -H "Content-Type: application/json" -d "$CHAT")"
expect_status "无凭证访问对话" "$code" "401"

code="$(gw POST /v1/chat/completions "${PORTAL_TOKEN}" "$CHAT")"
expect_status "portal JWT 访问对话（aud 不匹配）" "$code" "403"

code="$(gw POST /v1/chat/completions "${MCP_KEY}" "$CHAT")"
expect_status "mcp Key 访问对话" "$code" "403"

code="$(gw POST /v1/chat/completions "${AI_KEY}" "$CHAT")"
expect_status "ai Key 访问对话" "$code" "200"
if [ "$code" = "200" ]; then
  if python3 -c "import json,sys; json.load(open('${RUN_DIR}/last.body'))" 2>/dev/null; then
    ok "对话响应为 JSON"
  else
    bad "对话响应非 JSON: $(head -c 200 "${RUN_DIR}/last.body")"
  fi
  rid="$(python3 -c "
import sys
p='${RUN_DIR}/last.hdr'
for line in open(p, errors='ignore'):
    if line.lower().startswith('x-request-id:'):
        print(line.split(':',1)[1].strip()); break
")"
  if [ -n "$rid" ]; then
    ok "响应含 X-Request-Id=${rid}"
  else
    bad "响应缺少 X-Request-Id"
  fi
fi

STREAM='{"model":"gpt-4o-mini","stream":true,"messages":[{"role":"user","content":"ping"}]}'
code="$(curl -sS --no-buffer --max-time 15 -D "${RUN_DIR}/last.hdr" -o "${RUN_DIR}/last.body" -w '%{http_code}' \
  -X POST "${GW_URL}/v1/chat/completions" \
  -H "Authorization: Bearer ${AI_KEY}" \
  -H "Content-Type: application/json" \
  -d "$STREAM")"
expect_status "流式对话 stream=true" "$code" "200"
if [ "$code" = "200" ]; then
  if grep -q "data:" "${RUN_DIR}/last.body" && grep -q "\[DONE\]" "${RUN_DIR}/last.body"; then
    ok "流式响应含 data: 与 [DONE]"
  else
    bad "流式响应格式不符合预期: $(head -c 300 "${RUN_DIR}/last.body")"
  fi
fi

FB='{"model":"qwen-plus","messages":[{"role":"user","content":"ping"}]}'
code="$(gw POST /v1/chat/completions "${AI_KEY}" "$FB")"
expect_status "qwen-plus 失败后 fallback" "$code" "200"
if [ "$code" = "200" ]; then
  if python3 -c "
import json
d=json.load(open('${RUN_DIR}/last.body'))
text=d['choices'][0]['message']['content']
assert 'qwen-turbo' in text or 'poc-ok' in text
"; then
    ok "fallback 落到 qwen-turbo/mock"
  else
    bad "fallback 响应不符合预期: $(head -c 200 "${RUN_DIR}/last.body")"
  fi
fi

opt() {
  path="$1"
  curl -sS -o "${RUN_DIR}/last.body" -w '%{http_code}' -X OPTIONS "${GW_URL}${path}" \
    -H "Origin: http://127.0.0.1:8099" \
    -H "Access-Control-Request-Method: POST"
}

code="$(opt /v1/chat/completions)"
expect_status "OPTIONS /v1/chat/completions" "$code" "200"
code="$(opt /v1/workflows/invoke)"
expect_status "OPTIONS /v1/workflows/invoke" "$code" "200"
code="$(opt /mcp)"
expect_status "OPTIONS /mcp" "$code" "200"
code="$(opt /sse)"
expect_status "OPTIONS /sse" "$code" "200"

code="$(gw POST /v1/workflows/invoke "${AI_KEY}" '{"foo":1}')"
expect_status "ai.chat Key 调用工作流" "$code" "403"
code="$(gw POST /v1/workflows/invoke "${WF_KEY}" '{"foo":1}')"
expect_status "workflow Key 调用工作流" "$code" "200"
if [ "$code" = "200" ]; then
  if python3 -c "import json; assert json.load(open('${RUN_DIR}/last.body')).get('poc') is True"; then
    ok "工作流 mock 响应 poc=true"
  else
    bad "工作流响应不符合预期: $(head -c 200 "${RUN_DIR}/last.body")"
  fi
fi

if curl -sf "http://127.0.0.1:8092/actuator/health" >/dev/null 2>&1; then
  code="$(gw POST /mcp "${AI_KEY}" "$MCP_LIST")"
  expect_status "ai Key 访问 MCP" "$code" "403"
  code="$(gw POST /mcp "${MCP_KEY}" "$MCP_LIST")"
  expect_status "mcp Key 访问 tools/list" "$code" "200"
  if [ "$code" = "200" ]; then
    if python3 -c "
import json
d=json.load(open('${RUN_DIR}/last.body'))
tools=(d.get('result') or {}).get('tools') or []
assert any(t.get('name')=='demo.ping' for t in tools)
ping=next(t for t in tools if t.get('name')=='demo.ping')
schema=ping.get('inputSchema') or {}
assert schema.get('type')=='object'
assert '$schema' not in schema
"; then
      ok "tools/list 含 demo.ping"
    else
      bad "tools/list 内容不符合预期: $(head -c 300 "${RUN_DIR}/last.body")"
    fi
  fi
  CALL='{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"demo.ping","arguments":{}}}'
  code="$(gw POST /mcp "${MCP_KEY}" "$CALL")"
  expect_status "mcp Key tools/call demo.ping" "$code" "200"
  if [ "$code" = "200" ]; then
    if python3 -c "
import json
d=json.load(open('${RUN_DIR}/last.body'))
assert 'error' not in d
text=((d.get('result') or {}).get('content') or [{}])[0].get('text') or ''
assert 'demo.ping' in text
assert '\"ok\":true' in text.replace(' ', '') or '\"ok\": true' in text
"; then
      ok "demo.ping 返回固定 JSON"
    else
      bad "demo.ping 响应不符合预期: $(head -c 400 "${RUN_DIR}/last.body")"
    fi
  fi
  code="$(gw POST /mcp "${MCP_LIMITED_KEY}" "$CALL")"
  expect_status "仅 propose 的 Key 调 demo.ping（HTTP）" "$code" "200"
  if [ "$code" = "200" ]; then
    if python3 -c "
import json
d=json.load(open('${RUN_DIR}/last.body'))
err=d.get('error') or {}
assert err, d
assert 'Missing scope' in str(err.get('message',''))
"; then
      ok "工具级 scope 拦截 Missing scope"
    else
      bad "未拦截工具越权: $(head -c 300 "${RUN_DIR}/last.body")"
    fi
  fi
  code="$(curl -sS --max-time 5 -D "${RUN_DIR}/last.hdr" -o "${RUN_DIR}/last.body" -w '%{http_code}' \
    "${GW_URL}/sse" -H "Authorization: Bearer ${AI_KEY}")"
  expect_status "ai Key 访问 /sse" "$code" "403"
  code="$(curl -sS --max-time 5 -D "${RUN_DIR}/last.hdr" -o "${RUN_DIR}/last.body" -w '%{http_code}' \
    "${GW_URL}/sse" -H "Authorization: Bearer ${MCP_KEY}")"
  expect_status "mcp Key 访问 /sse" "$code" "200"
  if [ "$code" = "200" ]; then
    if grep -q "event: endpoint" "${RUN_DIR}/last.body"; then
      ok "/sse 返回 endpoint 事件"
    else
      bad "/sse 响应不符合预期: $(head -c 200 "${RUN_DIR}/last.body")"
    fi
  fi
else
  log "跳过 MCP /sse 用例（8092 未就绪）"
fi

code="$(gw POST /v1/chat/completions "${REV_KEY}" "$CHAT")"
expect_status "吊销前对话" "$code" "200"
del="$(curl -sS -o "${RUN_DIR}/last.body" -w '%{http_code}' -X DELETE \
  "${IAM_URL}/api/v1/tenants/${TENANT_ID}/agent-keys/${REV_KEY_ID}" \
  -H "Authorization: Bearer ${PORTAL_TOKEN}")"
expect_status "IAM 吊销 Agent Key" "$del" "200"
code="$(gw POST /v1/chat/completions "${REV_KEY}" "$CHAT")"
expect_status "吊销后对话" "$code" "401"

hit429=0
n=0
while [ "$n" -lt 8 ]; do
  c="$(gw POST /v1/chat/completions "${AI_KEY}" "$CHAT")"
  if [ "$c" = "429" ]; then
    hit429=1
    break
  fi
  n=$((n + 1))
done
if [ "$hit429" = "1" ]; then
  ok "租户 poc 限频返回 429"
else
  bad "未观察到 429（CHAT_LIMIT_COUNT 可能未生效或窗口未重置）"
fi
code="$(gw POST /v1/chat/completions "${B_KEY}" "$CHAT")"
expect_status "租户 poc-b 在 poc 已 429 时仍可对话" "$code" "200"

log ""
log "结果: PASS=${PASS} FAIL=${FAIL}"
log "ai Key:  ${RUN_DIR}/ai.key"
log "mcp Key: ${RUN_DIR}/mcp.key"
log "wf Key:  ${RUN_DIR}/wf.key"
log "浏览器页: ${DEMO_DIR}/index.html （python3 -m http.server 8099 --directory ${DEMO_DIR}）"
if [ "$FAIL" -ne 0 ]; then
  exit 1
fi
