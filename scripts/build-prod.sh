#!/bin/bash
# scripts/build-prod.sh
# 生产机：从 tar 加载 iam-app 镜像，打 :latest，可选立刻 compose up。
# 用法：
#   export TAR_DIR=/tmp/images_uploaded/iam
#   export COMPOSE_FILE=/opt/iam/docker-compose-prod.yml
#   export ENV_FILE=/opt/iam/.env.prod
#   ./scripts/build-prod.sh

RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m'

TAR_DIR="${TAR_DIR:-/tmp/images_uploaded/iam}"

if [ ! -d "$TAR_DIR" ]; then
    echo -e "${RED}错误: 目录不存在 - $TAR_DIR${NC}"
    exit 1
fi

mapfile -t tar_files < <(find "$TAR_DIR" -maxdepth 1 -type f \( -name "*.tar" -o -name "*.tar.gz" -o -name "*.tgz" \) | sort -r)

if [ ${#tar_files[@]} -eq 0 ]; then
    echo -e "${RED}错误: 在 $TAR_DIR 中没有找到 tar 文件${NC}"
    exit 1
fi

echo -e "${BLUE}========================================${NC}"
echo -e "${GREEN}找到以下 Docker 镜像文件:${NC}"
echo -e "${BLUE}========================================${NC}"
for i in "${!tar_files[@]}"; do
    filename=$(basename "${tar_files[$i]}")
    size=$(du -h "${tar_files[$i]}" | cut -f1)
    echo -e "  ${YELLOW}$((i+1))${NC}) $filename ${BLUE}($size)${NC}"
done
echo -e "${BLUE}========================================${NC}"
echo -e "  ${YELLOW}0${NC}) 退出"
echo -e "${BLUE}========================================${NC}"

while true; do
    read -p "请选择要加载的镜像 [0-${#tar_files[@]}]: " choice

    if ! [[ "$choice" =~ ^[0-9]+$ ]]; then
        echo -e "${RED}请输入有效的数字${NC}"
        continue
    fi

    if [ "$choice" -eq 0 ]; then
        echo -e "${GREEN}退出脚本${NC}"
        exit 0
    fi

    if [ "$choice" -ge 1 ] && [ "$choice" -le ${#tar_files[@]} ]; then
        selected_tar="${tar_files[$((choice-1))]}"
        break
    else
        echo -e "${RED}选择无效，请重新输入${NC}"
    fi
done

echo -e "${BLUE}========================================${NC}"
echo -e "${GREEN}你选择了:${NC} $(basename "$selected_tar")"
echo -e "${BLUE}========================================${NC}"

while true; do
    echo -e "${YELLOW}请确认是否加载此镜像？${NC}"
    read -p "按 Enter/y 键继续，输入 n 取消 " confirm

    if [ -z "$confirm" ]; then
        echo -e "已确认，继续执行...${NC}"
        break
    fi

    if [[ "$confirm" =~ ^[Yy]$ ]]; then
        echo -e "${GREEN}已确认，继续执行...${NC}"
        break
    fi

    if [[ "$confirm" =~ ^[Nn]$ ]]; then
        echo -e "${RED}已取消加载${NC}"
        exit 0
    fi

    echo -e "${RED}无效输入，请输入 y、n 或直接按 Enter${NC}"
done

echo -e "${YELLOW}正在加载镜像...${NC}"
load_output=$(docker load -i "$selected_tar")
load_status=$?

echo "$load_output"

if [ $load_status -eq 0 ]; then
    echo -e "${GREEN}✓ 镜像加载成功！${NC}"
else
    echo -e "${RED}✗ 镜像加载失败，请检查文件格式${NC}"
    exit 1
fi

loaded_image=$(echo "$load_output" | grep -oE 'Loaded image: .*' | head -n1 | sed 's/Loaded image: //')
if [ -z "$loaded_image" ]; then
    echo -e "${RED}✗ 无法从加载输出中解析镜像名，跳过 latest 标记${NC}"
    exit 1
fi

repo="${loaded_image%:*}"
version="${loaded_image##*:}"
echo -e "${BLUE}========================================${NC}"
echo -e "${GREEN}已加载镜像:${NC} $loaded_image"
echo -e "${GREEN}解析版本:${NC}   $version"

echo -e "${YELLOW}正在生成 ${repo}:latest 并写入版本 label...${NC}"
echo "FROM ${loaded_image}" | docker build \
    --label "org.opencontainers.image.version=${version}" \
    -t "${repo}:latest" -

if [ $? -eq 0 ]; then
    echo -e "${GREEN}✓ 已生成 ${repo}:latest (version=${version})${NC}"
    echo -e "  查看版本: ${BLUE}docker inspect --format '{{ index .Config.Labels \"org.opencontainers.image.version\" }}' ${repo}:latest${NC}"
else
    echo -e "${RED}✗ 生成 ${repo}:latest 失败${NC}"
    exit 1
fi

echo -e "${BLUE}========================================${NC}"
echo -e "${GREEN}当前所有 Docker 镜像:${NC}"
echo -e "${BLUE}========================================${NC}"
docker images

COMPOSE_FILE="${COMPOSE_FILE:-/opt/iam/docker-compose-prod.yml}"
ENV_FILE="${ENV_FILE:-/opt/iam/.env.prod}"
DEPLOY_CMD="docker compose -f $COMPOSE_FILE --env-file $ENV_FILE up -d --pull never --no-deps app"
echo ""
echo -e "${BLUE}========================================${NC}"
echo -e "${YELLOW}是否立即部署 app 服务？${NC}"
echo -e "  ${BLUE}$DEPLOY_CMD${NC}"
read -p "按 Enter/y 部署，输入 n 跳过 " deploy_confirm

if [[ -z "$deploy_confirm" || "$deploy_confirm" =~ ^[Yy]$ ]]; then
    echo -e "${YELLOW}正在部署...${NC}"
    eval "$DEPLOY_CMD"

    if [ $? -ne 0 ]; then
        echo -e "${RED}✗ 部署命令执行失败${NC}"
        exit 1
    fi
    echo -e "${GREEN}✓ 部署命令已执行${NC}"

    echo -e "${BLUE}========================================${NC}"
    echo -e "${GREEN}latest 镜像信息:${NC}"
    echo -e "${BLUE}========================================${NC}"
    latest_id=$(docker images "${repo}:latest" --format '{{.ID}}')
    latest_size=$(docker images "${repo}:latest" --format '{{.Size}}')
    echo "镜像     : ${repo}:latest"
    echo "ImageID  : $latest_id"
    echo "Size     : $latest_size"

    echo -e "${BLUE}========================================${NC}"
    echo -e "${GREEN}正在运行的 app 容器:${NC}"
    echo -e "${BLUE}========================================${NC}"
    running_id=$(docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" ps -q app)
    if [ -n "$running_id" ]; then
        container_name=$(docker ps --filter "id=$running_id" --format '{{.Names}}')
        container_image=$(docker ps --filter "id=$running_id" --format '{{.Image}}')
        running_image_id=$(docker inspect "$running_id" --format '{{json .}}' \
            | grep -oE '"Image":"sha256:[0-9a-f]+' | head -n1 | cut -d: -f3 | cut -c1-12)
        echo "容器名     : $container_name"
        echo "镜像名     : $container_image"
        echo "Compose    : $COMPOSE_FILE"
        echo "部署命令   : $DEPLOY_CMD"
        echo "运行ImageID: $running_image_id"

        if [ "$running_image_id" == "$latest_id" ]; then
            echo -e "${GREEN}✓ 当前运行 $running_image_id (size: $latest_size)，已是最新 latest${NC}"
        else
            echo -e "${YELLOW}⚠ 当前运行 $running_image_id （有最新版本：$latest_id $latest_size）${NC}"
        fi
    else
        echo -e "${RED}✗ 未找到正在运行的 app 容器${NC}"
    fi

    echo ""
    echo -e "${GREEN}完成！${NC}"
    echo "查看日志： docker compose -f $COMPOSE_FILE --env-file $ENV_FILE logs -tf app"
else
    echo -e "${GREEN}已跳过部署。${NC}"
    echo "已将该版本标记为 latest，yml 引用 :latest 即可，无需修改版本号。"
    echo ""
    echo "手动部署： $DEPLOY_CMD"
    echo "查看日志： docker compose -f $COMPOSE_FILE --env-file $ENV_FILE logs -tf app"
fi
