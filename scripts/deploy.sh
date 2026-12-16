#!/usr/bin/env bash
# 使用 docker/.env.test 或 docker/.env.prod 部署 IAM。
# 首次部署：
#   cp docker/env.test.example docker/.env.test
#   cp docker/env.prod.example docker/.env.prod
#   ./scripts/deploy.sh test
#   ./scripts/deploy.sh prod
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"

ENVIRONMENT="${1:-}"
ACTION="${2:-up}"

case "$ENVIRONMENT" in
    test)
        COMPOSE_FILE="$PROJECT_ROOT/docker/docker-compose.yml"
        ENV_FILE="${ENV_FILE:-$PROJECT_ROOT/docker/.env.test}"
        ;;
    prod)
        COMPOSE_FILE="$PROJECT_ROOT/docker/docker-compose-prod.yml"
        ENV_FILE="${ENV_FILE:-$PROJECT_ROOT/docker/.env.prod}"
        ;;
    *)
        echo "用法: $0 test|prod [config|up|restart]"
        echo "可用 ENV_FILE=/path/to/.env 覆盖默认环境文件。"
        exit 1
        ;;
esac

if [[ ! -f "$ENV_FILE" ]]; then
    echo "错误: 环境文件不存在: $ENV_FILE"
    echo "请先复制 docker/env.${ENVIRONMENT}.example，并填写真实配置。"
    exit 1
fi

require_value() {
    local key="$1"
    local line value
    line="$(grep -E "^[[:space:]]*${key}=" "$ENV_FILE" | tail -n 1 || true)"
    value="${line#*=}"
    value="${value%$'\r'}"
    if [[ -z "$line" || -z "$value" || "$value" == *"<"* || "$value" == *"change-me"* || "$value" == *"changeme"* ]]; then
        echo "错误: $ENV_FILE 中必须填写非占位值: $key"
        exit 1
    fi
}

required=(
    SPRING_DATASOURCE_URL
    SPRING_DATASOURCE_USERNAME
    SPRING_DATASOURCE_PASSWORD
    IAM_ISSUER
    IAM_JWT_SECRET
    IAM_INTERNAL_API_KEY
    IAM_OAUTH_AI_GATEWAY_CLIENT_SECRET
    IAM_OAUTH_MCP_GATEWAY_CLIENT_SECRET
)

if [[ "$ENVIRONMENT" == "prod" ]]; then
    required+=(
        IAM_JWT_PRIVATE_KEY_PEM
        IAM_JWT_PUBLIC_KEY_PEM
        IAM_OAUTH_PORTAL_REDIRECT_URIS
    )
fi

for key in "${required[@]}"; do
    require_value "$key"
done

compose=(docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE")
"${compose[@]}" config --quiet

case "$ACTION" in
    config)
        "${compose[@]}" config
        ;;
    up)
        if [[ "$ENVIRONMENT" == "test" ]]; then
            "${compose[@]}" pull app
        fi
        "${compose[@]}" up -d --pull never app
        ;;
    restart)
        "${compose[@]}" up -d --pull never --force-recreate app
        ;;
    *)
        echo "错误: 操作必须是 config、up 或 restart"
        exit 1
        ;;
esac

if [[ "$ACTION" != "config" ]]; then
    "${compose[@]}" ps app
    echo "查看日志: docker compose -f $COMPOSE_FILE --env-file $ENV_FILE logs -tf app"
fi
