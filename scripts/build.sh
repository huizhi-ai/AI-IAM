#!/bin/bash
# scripts/build.sh
# 用法示例：
# 动作规则：
#   不传参数                 仅构建（默认），不推送。dev / uat / prod 规则相同
#   -a / --all / all         构建 + 推送（推送后触发该环境 DevOps 部署）
#   -p / --push / push       仅推送本地已构建的镜像，不构建（可跟仓库地址）
#
# ./scripts/build.sh                            # 仅构建 dev：iam-app:latest
# ./scripts/build.sh dev                        # 同上，仅构建
# ./scripts/build.sh uat                        # 仅构建 uat：127.0.0.1:5000/iam-app-uat:latest
# ./scripts/build.sh dev -a                     # 同 dev --all / dev all：构建 + 推送 dev
# ./scripts/build.sh uat all                    # 同 uat -a / uat --all：构建 + 推送 uat
# ./scripts/build.sh uat -p                     # 同 uat --push / uat push：仅推送，不构建
# ./scripts/build.sh -p 192.168.1.100:5000      # 仅推送 dev 镜像到指定仓库
# ./scripts/build.sh prod                       # 生产构建：自动基于最新 git tag 递增版本，导出 iam-app_x.y.z.tar
# ./scripts/build.sh -e prod                    # 同上（自动递增）
# ./scripts/build.sh -e prod -v 1.2.3 -f        # 生产构建指定版本，-f 强制覆盖保护
# ./scripts/build.sh prod 1.2.3 -f              # 位置参数写法，同上
# ./scripts/build.sh dev --vite.VITE_FEATURE_FLAG=false
# ./scripts/build.sh uat --vite.VITE_FEATURE_FLAG=false --vite.VITE_FOO=bar all
# ./scripts/build.sh uat -a --vite.VITE_BASE=/xxx   # 网关前缀，变量名就是 Vite 读取的 VITE_BASE；不传默认 /iam/
# ./scripts/build.sh uat --vite.VITE_BASE=/         # 不加前缀
# --vite.NAME=value 可重复，NAME 即注入的环境变量名。同名以后面的为准，只在构建时生效
# 默认 --platform linux/amd64（eclipse-temurin:17-jre-alpine 无 arm64；Windows x86 无变化）
#   PLATFORM=linux/arm64 ./scripts/build.sh   # 仅当基础镜像支持时覆盖
#
# 镜像名（dev/uat tag 均为 latest，靠仓库和镜像名区分；commit 写在 label 里）：
#   dev  -> iam-app-dev:latest  仓库 127.0.0.1:5000
#   uat  -> iam-app-uat:latest  仓库 127.0.0.1:5000
#   prod -> iam-app:<version>   本地镜像 + tar
#
# 镜像 label（dev/uat 自动写入最近一次 commit，msg 仅取第一行）：
#   - git.commit                        如: 7e80bf7 - feat(web): 租户与组织新增「钉钉组织架构同步」页面
#   - org.opencontainers.image.revision 如: 7e80bf7
#
# DevOps Console 自动部署（dev/uat 推送到该环境默认仓库时触发，即 all / push）：
#   - 默认开启；可用 DEVOPS_AUTO_DEPLOY=0 关闭
#   - dev 控制台 http://127.0.0.1:7000
#   - uat 控制台 http://127.0.0.1:7000
#   - 可配环境变量：
#       DEVOPS_CONSOLE_URL=...          # 设了就不再按环境改地址
#       DEVOPS_PROJECT=iam
#       DEVOPS_SERVICE=app
#       DEVOPS_NO_DEPS=true
#       DEVOPS_BUILD=false
#
# prod 版本规则：
#   - 带 -v/位置版本号：必须加 -f 才允许构建（防止误重建已发布版本）
#   - 不带版本号：从最新版本 tag (vN.N.N) 自动递增
#   - git tag 带 v 前缀 (如 v1.2.3)；image/tar 用纯版本号 (1.2.3)
#   - 进位：patch 满100进minor，minor 满10进major（如 1.2.99->1.3.0, 1.9.99->2.0.0）
set -e  # 遇到错误立即退出
# Git Bash(MSYS) 会把传给 docker 的 "/" 改写成 "D:/Program Files/Git/"，导致 VITE_BASE 错误，这里关闭路径转换
export MSYS_NO_PATHCONV=1
export MSYS2_ARG_CONV_EXCL='*'

# 获取脚本所在目录的上一级（项目根目录）
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
DEV_REGISTRY="127.0.0.1:5000"
UAT_REGISTRY="127.0.0.1:5000"
DEVOPS_DEV_URL="http://127.0.0.1:7000"
DEVOPS_UAT_URL="http://127.0.0.1:7000"
# prod 推送未指定仓库时，仍走 dev 仓库
DEFAULT_REGISTRY="$DEV_REGISTRY"

# 默认参数
ENV="dev"
VERSION=""
DO_BUILD=1            # 默认构建；-p/--push/push 时关闭
DO_PUSH=0             # 默认不推送；-a/--all/all、-p/--push/push 时开启
PUSH_REGISTRY=""
PUSH_REGISTRY_EXPLICIT=0
FORCE=0               # -f：显式指定版本时，必须带 -f 才允许构建（覆盖保护）
VERSION_EXPLICIT=0    # 是否通过 -v/位置参数显式指定了版本
TAG_ALREADY_EXISTS=0  # -f 模式下该版本 tag 已存在时置 1，跳过打 tag / push
IMAGE_REPO=""
ENV_REGISTRY=""
# alpine Temurin 目前只有 amd64；Mac ARM 不指定会拉不到镜像。Windows/Linux x86 本来就是这个架构。
PLATFORM="${PLATFORM:-linux/amd64}"

# devops console 自动部署（dev/uat push 到该环境默认仓库时默认开启；可通过环境变量关闭）
AUTO_DEPLOY="${DEVOPS_AUTO_DEPLOY:-1}"
DEVOPS_CONSOLE_URL_EXPLICIT=0
if [[ -n "${DEVOPS_CONSOLE_URL:-}" ]]; then
    DEVOPS_CONSOLE_URL_EXPLICIT=1
fi
DEVOPS_PROJECT="${DEVOPS_PROJECT:-iam}"
DEVOPS_SERVICE="${DEVOPS_SERVICE:-app}"
DEVOPS_NO_DEPS="${DEVOPS_NO_DEPS:-true}"
DEVOPS_BUILD="${DEVOPS_BUILD:-false}"

# 解析参数
# 支持两种写法（必须按顺序，env 在前 version 在后）：
#   ./scripts/build.sh prod 1.0.1            # 位置参数
#   ./scripts/build.sh -e prod -v 1.0.1      # 选项参数
# 动作：-a/--all/all 构建+推送；-p/--push/push 仅推送；默认仅构建。dev 与 uat 相同
# --vite.NAME=value：NAME 是 Vite 真实读取的变量（如 VITE_FEATURE_FLAG），可重复。
# 构建时写成 .env.production.local 再 npm run build。网关前缀用 --vite.VITE_BASE。
VITE_KEYS=()
VITE_VALS=()
VITE_FROM_CLI=0
VITE_BUILD_ENV=""
POSITIONAL=()

normalize_vite_base() {
    local raw="$1"
    raw="${raw//[[:space:]]/}"
    raw="${raw#/}"
    raw="${raw%/}"
    if [[ -z "$raw" ]]; then echo "/"; else echo "/$raw/"; fi
}

quote_env_value() {
    local v="$1"
    v="${v//\\/\\\\}"
    v="${v//\"/\\\"}"
    printf '"%s"' "$v"
}

die() {
    echo "错误: $*" >&2
    exit 1
}

add_vite() {
    local key="$1"
    local val="$2"
    local i
    [[ "$key" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]] || die "--vite.${key} 的名字不合法，只能是字母、数字和下划线"
    [[ "$val" != *$'\n'* && "$val" != *$'\r'* ]] || die "--vite.${key} 的值不能换行"
    if [[ "$key" == "VITE_BASE" ]]; then
        val="$(normalize_vite_base "$val")"
    elif [[ -z "$val" ]]; then
        die "--vite.${key} 需要一个值，如 --vite.VITE_FEATURE_FLAG=false"
    fi
    VITE_FROM_CLI=1
    if [[ ${#VITE_KEYS[@]} -gt 0 ]]; then
        for i in "${!VITE_KEYS[@]}"; do
            if [[ "${VITE_KEYS[$i]}" == "$key" ]]; then
                VITE_VALS[$i]="$val"
                return
            fi
        done
    fi
    VITE_KEYS+=("$key")
    VITE_VALS+=("$val")
}

encode_vite_env() {
    local raw="$1"
    local encoded=""
    encoded="$(printf '%s' "$raw" | base64 -w 0 2>/dev/null || true)"
    if [[ -z "$encoded" ]]; then
        encoded="$(printf '%s' "$raw" | base64 2>/dev/null || true)"
    fi
    encoded="$(printf '%s' "$encoded" | tr -d '\r\n')"
    [[ -n "$encoded" ]] || die "base64 编码前端变量失败（需要本机 base64 命令）"
    printf '%s' "$encoded"
}

while [[ $# -gt 0 ]]; do
    case $1 in
        -e|--env)
            ENV="$2"
            shift 2
            ;;
        -v|--version)
            VERSION="$2"
            VERSION_EXPLICIT=1
            shift 2
            ;;
        -f|--force)
            FORCE=1
            shift
            ;;
        -a|--all|all)
            DO_BUILD=1
            DO_PUSH=1
            shift
            ;;
        -p|--push|push)
            DO_BUILD=0
            DO_PUSH=1
            shift
            # 下一个参数是仓库地址时才消费；环境名和动作词留给后面的参数
            if [[ -n "${1:-}" && "$1" != -* && "$1" != "dev" && "$1" != "uat" && "$1" != "prod" && "$1" != "all" && "$1" != "push" ]]; then
                PUSH_REGISTRY="$1"
                PUSH_REGISTRY_EXPLICIT=1
                shift
            fi
            ;;
        --vite.prefix|--vite.prefix=*|--vite-prefix|--vite-prefix=*)
            die "网关前缀请写成 --vite.VITE_BASE=/xxx"
            ;;
        --vite.*=*)
            vite_spec="${1#--vite.}"
            add_vite "${vite_spec%%=*}" "${vite_spec#*=}"
            shift
            ;;
        --vite.*)
            die "--vite.NAME 需要值，如 --vite.VITE_FEATURE_FLAG=false"
            ;;
        -*)
            echo "未知参数: $1"
            echo "用法: $0 [dev|uat|prod] [version] [-a|--all|all] [-p|--push|push [registry_url]] [--vite.NAME=value ...]"
            echo "      默认仅构建；-a/--all/all 构建+推送；-p/--push/push 仅推送"
            echo "      --vite.NAME=value 可重复，NAME 为 Vite 变量名，如 --vite.VITE_FEATURE_FLAG=false"
            exit 1
            ;;
        *)
            POSITIONAL+=("$1")  # 收集位置参数：第1个是 env，第2个是 version
            shift
            ;;
    esac
done

# 处理位置参数：按顺序 env、version（不覆盖已通过 -e/-v 显式指定的值）
if [[ ${#POSITIONAL[@]} -ge 1 && "$ENV" == "dev" ]]; then
    ENV="${POSITIONAL[0]}"
fi
if [[ ${#POSITIONAL[@]} -ge 2 && -z "$VERSION" ]]; then
    VERSION="${POSITIONAL[1]}"
    VERSION_EXPLICIT=1
fi

if [[ "$VITE_FROM_CLI" -eq 1 && "$DO_BUILD" -eq 0 ]]; then
    die "只推送不会改前端变量，去掉 --vite.* 或改用 -a/--all/all"
fi

# ----------------------------
# DevOps Console auto deploy
# ----------------------------
devops_post_compose_action() {
    local action="$1"
    local service="$2"
    local url="${DEVOPS_CONSOLE_URL%/}/api/docker/compose/${DEVOPS_PROJECT}/action"
    local payload
    if [[ "$action" == "up" ]]; then
        payload="{\"action\":\"$action\",\"service\":\"$service\",\"no_deps\":$DEVOPS_NO_DEPS,\"build\":$DEVOPS_BUILD,\"wait\":true}"
    else
        payload="{\"action\":\"$action\",\"service\":\"$service\",\"wait\":true}"
    fi
    echo "➡️  DevOps Console: POST $url $payload" >&2
    curl -sS -X POST -H "Content-Type: application/json" -d "$payload" "$url"
}

devops_extract_operation_id() {
    # 从 {"operationId": 123, ...} 提取 operationId
    sed -n 's/.*"operationId"[[:space:]]*:[[:space:]]*\([0-9]\+\).*/\1/p' | head -n1
}

devops_auto_deploy_if_needed() {
    # dev/uat 且 push 到该环境默认仓库时自动触发；可用 DEVOPS_AUTO_DEPLOY=0 关闭
    if [[ "$AUTO_DEPLOY" == "0" ]]; then
        return 0
    fi
    if [[ "$ENV" != "dev" && "$ENV" != "uat" ]]; then
        return 0
    fi
    if [[ "$PUSH_REGISTRY" != "$ENV_REGISTRY" ]]; then
        return 0
    fi
    echo ""
    echo "🚀 自动触发 DevOps Console 部署: project=$DEVOPS_PROJECT service=$DEVOPS_SERVICE"
    local resp op_id

    resp="$(devops_post_compose_action "pull" "$DEVOPS_SERVICE")"
    op_id="$(echo "$resp" | devops_extract_operation_id)"
    if [[ -z "$op_id" ]]; then
        echo "❌ DevOps Console pull 返回异常：$resp"
        return 1
    fi
    echo "✅ pull 已触发: operationId=$op_id"
    echo "   查看日志: ${DEVOPS_CONSOLE_URL%/}/api/operations/${op_id}/output"

    resp="$(devops_post_compose_action "up" "$DEVOPS_SERVICE")"
    op_id="$(echo "$resp" | devops_extract_operation_id)"
    if [[ -z "$op_id" ]]; then
        echo "❌ DevOps Console run(up) 返回异常：$resp"
        return 1
    fi
    echo "✅ run 已触发: operationId=$op_id"
    echo "   查看日志: ${DEVOPS_CONSOLE_URL%/}/api/operations/${op_id}/output"
    echo "   DevOps Console: ${DEVOPS_CONSOLE_URL%/}/"
}

# 切换到项目根目录
cd "$PROJECT_ROOT"

# 按环境确定镜像名、仓库、DevOps 控制台
case "$ENV" in
    dev)
        IMAGE_REPO="iam-app-dev"
        ENV_REGISTRY="$DEV_REGISTRY"
        if [[ "$DEVOPS_CONSOLE_URL_EXPLICIT" -eq 0 ]]; then
            DEVOPS_CONSOLE_URL="$DEVOPS_DEV_URL"
        fi
        ;;
    uat)
        IMAGE_REPO="iam-app-uat"
        ENV_REGISTRY="$UAT_REGISTRY"
        if [[ "$DEVOPS_CONSOLE_URL_EXPLICIT" -eq 0 ]]; then
            DEVOPS_CONSOLE_URL="$DEVOPS_UAT_URL"
        fi
        ;;
    prod)
        IMAGE_REPO="iam-app"
        ENV_REGISTRY="$DEFAULT_REGISTRY"
        ;;
    *)
        echo "错误: 环境必须是 dev、uat 或 prod"
        exit 1
        ;;
esac

# 前端变量写进镜像构建用的 dotenv。VITE_BASE 未在命令行给出时：
#   沿用环境变量 VITE_BASE；也没有时默认 /iam/（dev/uat/prod 相同）
vite_base_set=0
if [[ ${#VITE_KEYS[@]} -gt 0 ]]; then
    for i in "${!VITE_KEYS[@]}"; do
        if [[ "${VITE_KEYS[$i]}" == "VITE_BASE" ]]; then
            vite_base_set=1
            VITE_BASE="${VITE_VALS[$i]}"
        fi
    done
fi
if [[ "$vite_base_set" -eq 0 ]]; then
    if [[ -n "${VITE_BASE+x}" ]]; then
        VITE_BASE="$(normalize_vite_base "$VITE_BASE")"
    else
        VITE_BASE="/iam/"
    fi
    VITE_KEYS+=("VITE_BASE")
    VITE_VALS+=("$VITE_BASE")
fi
export VITE_BASE

VITE_BUILD_ENV=""
for i in "${!VITE_KEYS[@]}"; do
    VITE_BUILD_ENV+="${VITE_KEYS[$i]}=$(quote_env_value "${VITE_VALS[$i]}")"$'\n'
    echo "ℹ️  前端变量 ${VITE_KEYS[$i]}=${VITE_VALS[$i]}"
done

if [[ "$DO_PUSH" -eq 1 && "$PUSH_REGISTRY_EXPLICIT" -eq 0 ]]; then
    PUSH_REGISTRY="$ENV_REGISTRY"
fi

# 版本进位规则（自定义，非标准 semver）：
#   major.minor.patch
#   patch 0-99，满 100 进 minor（patch=99 再 +1 -> minor+1, patch=0）
#   minor 0-9，满 10 进 major（minor=9 进位 -> major+1, minor=0）
#   major 不限
# 例：1.0.0 -> 1.0.1；1.2.99 -> 1.3.0；1.9.99 -> 2.0.0
bump_version() {
    local v="$1"
    local major minor patch
    IFS='.' read -r major minor patch <<< "$v"
    patch=$((patch + 1))
    if [[ $patch -ge 100 ]]; then
        patch=0
        minor=$((minor + 1))
    fi
    if [[ $minor -ge 10 ]]; then
        minor=0
        major=$((major + 1))
    fi
    echo "${major}.${minor}.${patch}"
}

# 从 git 的版本 tag（v 前缀）中取出最新版本号（纯数字，不含 v）
# 仅识别形如 vN.N.N 的 tag，自动忽略 1.0、list 之类的旧 tag
latest_version_from_git() {
    git tag --list \
        | grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' \
        | sed 's/^v//' \
        | sort -t. -k1,1n -k2,2n -k3,3n \
        | tail -n1
}

# dev/uat 默认版本为 latest；prod 走下面的 tag 递增
if [[ "$ENV" != "prod" && -z "$VERSION" ]]; then
    VERSION="latest"
fi

# 生产环境的版本号确定逻辑
if [[ "$ENV" == "prod" ]]; then
    if [[ "$VERSION_EXPLICIT" -eq 1 ]]; then
        # 显式指定了版本 -> 必须带 -f 才允许（覆盖保护，防止误重建已发布版本）
        if [[ "$FORCE" -ne 1 ]]; then
            echo "错误: 显式指定版本 $VERSION 需加 -f 强制构建"
            echo "      （或省略 -v，让脚本基于最新 git tag 自动递增版本）"
            exit 1
        fi
    else
        # 未指定版本 -> 基于最新版本 tag 自动递增
        local_latest="$(latest_version_from_git)"
        if [[ -z "$local_latest" ]]; then
            echo "错误: 未找到形如 vN.N.N 的版本 tag，无法自动递增，请用 -v 指定初始版本"
            echo "      例: ./scripts/build.sh -e prod -v 0.1.0 -f"
            exit 1
        fi
        VERSION="$(bump_version "$local_latest")"
        echo "ℹ️  自动版本: 最新 tag v$local_latest -> 新版本 $VERSION"
    fi
fi

# 生产环境构建前检查：必须在 master 分支且工作区干净，随后对该版本打 git tag
check_git_for_prod() {
    local branch
    branch="$(git rev-parse --abbrev-ref HEAD)"
    if [[ "$branch" != "master" ]]; then
        echo "错误: 生产构建必须在 master 分支，当前分支: $branch"
        exit 1
    fi
    if [[ -n "$(git status --porcelain)" ]]; then
        echo "错误: 生产构建要求 git 工作区干净，请先提交或暂存改动"
        git status --short
        exit 1
    fi
    # 版本 git tag 带 v 前缀
    local git_tag="v$VERSION"
    if git rev-parse -q --verify "refs/tags/$git_tag" >/dev/null; then
        if [[ "$FORCE" -eq 1 ]]; then
            # -f 且 tag 已存在：复用该已发布版本，跳过打 tag / push
            echo "ℹ️  git tag '$git_tag' 已存在，-f 模式将跳过打 tag 与 push"
            TAG_ALREADY_EXISTS=1
        else
            echo "错误: git tag '$git_tag' 已存在"
            exit 1
        fi
    fi
}

# 构建镜像
build_image() {
    local image_name=""
    local image_tag=""
    local vite_b64
    vite_b64="$(encode_vite_env "$VITE_BUILD_ENV")"

    if [[ "$ENV" != "prod" ]]; then
        image_name="$ENV_REGISTRY/$IMAGE_REPO"
        image_tag="$VERSION"

        local commit_sha commit_subject commit_info
        commit_sha="$(git rev-parse --short HEAD 2>/dev/null || echo 'unknown')"
        commit_subject="$(git log -1 --format='%s' 2>/dev/null | head -n1 | tr -d '\r')"
        if [[ -n "$commit_subject" ]]; then
            commit_info="${commit_sha} - ${commit_subject}"
        else
            commit_info="${commit_sha}"
        fi

        echo "准备构建镜像: $image_name:$image_tag"
        echo "  环境=$ENV  仓库=$ENV_REGISTRY  VITE_BASE=${VITE_BASE:-/}  platform=$PLATFORM"
        echo "  Label git.commit=$commit_info"
        echo "  Label org.opencontainers.image.revision=$commit_sha"
        docker build \
            --platform "$PLATFORM" \
            --build-arg VITE_BASE="${VITE_BASE:-/}" \
            --build-arg BUILD_VITE_ENV_B64="$vite_b64" \
            --label "git.commit=${commit_info}" \
            --label "org.opencontainers.image.revision=${commit_sha}" \
            -t "$image_name:$image_tag" \
            -f docker/Dockerfile .
    else
        check_git_for_prod

        image_name="$IMAGE_REPO"
        image_tag="$VERSION"
        echo "🏭 生产模式构建: $image_name:$image_tag  platform=$PLATFORM"
        docker build --platform "$PLATFORM" --build-arg VITE_BASE="${VITE_BASE:-/}" --build-arg BUILD_VITE_ENV_B64="$vite_b64" -t "$image_name:$image_tag" -f docker/Dockerfile .

        # 生产环境需要保存tar包
        local tar_name="${IMAGE_REPO}_${VERSION}.tar"
        echo "📦 保存镜像到: $tar_name"
        docker save "$image_name:$image_tag" -o "$tar_name"
        echo "✅ 镜像已保存: $(pwd)/$tar_name"

        # -f 模式下若该版本 tag 已存在，复用旧版本，整段跳过打 tag / push
        if [[ "$TAG_ALREADY_EXISTS" -eq 1 ]]; then
            echo "⏭️  版本 v$VERSION 的 tag 已存在，跳过打 tag 与 push"
        else
            # 镜像构建成功后再打 git tag，tag 名带 v 前缀（image version 为纯数字）
            local git_tag="v$VERSION"
            echo "🏷️  打 git tag: $git_tag"
            git tag "$git_tag"
            echo "✅ 已创建 git tag '$git_tag'"

            # 询问是否推送 tag 到 remote
            local remote
            remote="$(git remote | head -n1)"
            remote="${remote:-origin}"
            local tag_msg
            tag_msg="$(git log -1 --format='%s')"
            echo ""
            read -p "是否要 push tag: $git_tag (\"$tag_msg\") 到 remote [$remote]? 按 Enter/y 推送，n 跳过 " push_tag_confirm
            if [[ -z "$push_tag_confirm" || "$push_tag_confirm" =~ ^[Yy]$ ]]; then
                echo "📤 推送 tag: git push $remote $git_tag"
                git push "$remote" "$git_tag"
                echo "✅ tag 已推送到 $remote"
            else
                echo "⏭️  已跳过 push tag（如需手动推送: git push $remote $git_tag）"
            fi
        fi
    fi
}

# 推送镜像
push_image() {
    local source_image=""
    local target_image=""

    if [[ "$ENV" == "prod" ]]; then
        source_image="$IMAGE_REPO:$VERSION"
    else
        source_image="$ENV_REGISTRY/$IMAGE_REPO:$VERSION"
    fi
    target_image="$PUSH_REGISTRY/$IMAGE_REPO:$VERSION"

    echo "📤 准备推送镜像: $IMAGE_REPO:$VERSION 到:$PUSH_REGISTRY"
    docker tag "$source_image" "$target_image"
    echo "docker push $target_image"
    docker push "$target_image"
    echo "✅ 推送完成"
}

# 主执行流程：先按需构建，再按需推送（-p 时不构建）
if [[ "$DO_BUILD" -eq 1 ]]; then
    build_image
fi

if [[ "$DO_PUSH" -eq 1 ]]; then
    if [[ -z "$PUSH_REGISTRY" ]]; then
        echo "错误: 推送操作需要指定仓库地址"
        exit 1
    fi
    push_image
    devops_auto_deploy_if_needed
fi

echo "🎉 操作完成！"
