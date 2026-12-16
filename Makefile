.PHONY: help db db-down seed dev-api dev-web dev-mcp test verify build poc

help:
	@echo "AI-IAM Developer Targets:"
	@echo "  make db        Start local PostgreSQL (127.0.0.1:15432)"
	@echo "  make seed      Load optional examples/seed-demo.sql"
	@echo "  make dev-api   Start PostgreSQL + Spring Boot IAM (:8010)"
	@echo "  make dev-web   Start Vue 3 Admin Console (:8011)"
	@echo "  make dev-mcp   Start sample mcp-gateway (:8092)"
	@echo "  make test      Run backend, mcp-gateway, and web unit tests + Vite build"
	@echo "  make verify    Run full PostgreSQL Flyway integration tests (IT)"
	@echo "  make poc       Run end-to-end APISIX + LiteLLM + MCP PoC suite"

db:
	docker compose up -d

db-down:
	docker compose down

seed: db
	./scripts/dev-local.sh --seed --prepare-only

dev-api:
	./scripts/dev-local.sh

dev-web:
	cd web && ([ -d node_modules ] || npm ci) && npm run dev

dev-mcp:
	cd mcp-gateway && ./mvnw spring-boot:run

test:
	./mvnw -B test
	cd mcp-gateway && ./mvnw -B test
	cd web && ([ -d node_modules ] || npm ci) && npm test && npm run build

verify: db
	./scripts/dev-local.sh --prepare-only
	./mvnw -B verify

poc:
	cd gateway/demo && ./poc.sh
