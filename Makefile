# Standard targets, from the app contract of https://github.com/alexbosch3000/tools (docs/development/app-contract.md).
# Run `make help` to list them. CI runs `make ci` and nothing else.

TEST_DB := docker compose -f backend/src/test/docker-compose.yml -p task-tracker-test
MVN     := backend/mvnw -B -ntp -f backend/pom.xml

.DEFAULT_GOAL := help
.PHONY: help install lint test test-db test-backend audit build run image image-run smoke ci clean

help: ## List available targets
	@grep -E '^[a-z-]+:.*## ' $(MAKEFILE_LIST) | awk -F':.*## ' '{printf "  %-12s %s\n", $$1, $$2}'

install: ## Install dependencies exactly as locked
	npm ci --no-fund
	$(MVN) -q dependency:go-offline

lint: ## Check both OpenAPI contracts and their examples, then the Java code
	scripts/check-contracts.sh
	$(MVN) checkstyle:check

test: test-db test-backend ## Run every test (needs Docker)

test-db: ## Apply every migration to a throwaway PostgreSQL 18 and check the rules of the model (needs Docker)
	@trap '$(TEST_DB) down --volumes --timeout 1' EXIT && \
	{ $(TEST_DB) up --detach --wait || { $(TEST_DB) logs >&2; exit 1; }; } && \
	$(TEST_DB) exec -T postgres bash /repo/scripts/test-db.sh

test-backend: ## Run the tests of the backend on a throwaway PostgreSQL 18 (needs Docker)
	$(MVN) verify

audit: ## Fail on high or critical known vulnerabilities
	npm audit --audit-level=high
	scripts/audit-java.sh

build: ## Build backend/target/task-tracker.jar
	$(MVN) -DskipTests package

run: ## Start the application on ports 8080 and 8081, with a PostgreSQL that is erased at the end (needs Docker)
	$(MVN) spring-boot:test-run

# The next three targets fail until their step: a success would claim that something was started or checked.
image: ## Build the container image (from step 0.4)
	@echo "No container image before step 0.4 of docs/plan.md" >&2; exit 1

image-run: image ## Run the image with production-like hardening (from step 0.4)

smoke: image ## Check that the hardened image starts and answers (from step 0.4)

ci: install lint test audit build ## Run the same checks as CI

clean: ## Remove dependencies and build output
	rm -rf node_modules backend/target
