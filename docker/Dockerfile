# 测试：./scripts/build.sh
# 构建并推仓库：./scripts/build.sh -a（仅推送已构建镜像：./scripts/build.sh -p）
# 生产 tar：./scripts/build.sh prod

FROM node:22-alpine AS web-builder
WORKDIR /web

COPY web/package.json web/package-lock.json ./
RUN npm ci

COPY web/ ./
# 管理台部署前缀：直连 IAM 用默认 '/'；挂在网关 /iam 下时传 --build-arg VITE_BASE=/iam/
# 脚本把 Vite 变量打成 dotenv，经 BUILD_VITE_ENV_B64 写入 .env.production.local（.env.* 被 .dockerignore 排除，不能 COPY）。
# Vite production 构建会读这个文件，import.meta.env.VITE_* 和 vite.config.js 的 loadEnv 都从这里来。
ARG VITE_BASE=/
ARG BUILD_VITE_ENV_B64=
RUN if [ -n "$BUILD_VITE_ENV_B64" ]; then \
      printf '%s' "$BUILD_VITE_ENV_B64" | base64 -d > .env.production.local; \
    else \
      printf 'VITE_BASE="%s"\n' "$VITE_BASE" > .env.production.local; \
    fi \
 && npm run build

FROM maven:3.9.6-eclipse-temurin-17 AS builder
WORKDIR /app

COPY pom.xml ./
COPY docker/maven-settings.xml /root/.m2/settings.xml
RUN mvn -q -U -DskipTests -Dmaven.test.skip=true dependency:go-offline

COPY src src
COPY --from=web-builder /web/dist src/main/resources/static
RUN mvn -q -U -DskipTests -Dmaven.test.skip=true package \
    && jar=$(find target -maxdepth 1 -type f -name '*.jar' ! -name '*.original' | head -n1) \
    && cp "$jar" /app/app.jar

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

RUN addgroup -S iam && adduser -S iam -G iam \
    && mkdir -p /var/log/iam \
    && chown -R iam:iam /var/log/iam /app
COPY --from=builder --chown=iam:iam /app/app.jar /app/app.jar
USER iam

EXPOSE 8010

ENV SERVER_PORT=8010 \
    LOG_PATH=/var/log/iam

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
