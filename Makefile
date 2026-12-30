# Standard targets, from the app contract of https://github.com/alexbosch3000/tools (docs/development/app-contract.md).
# Run `make help` to list them. CI runs `make ci` and nothing else.

TEST_DB := docker compose -f backend/src/test/docker-compose.yml -p task-tracker-test

.DEFAULT_GOAL := help
.PHONY: help install lint test audit build run image image-run smoke ci clean

help: ## List available targets
	@grep -E '^[a-z-]+:.*## ' $(MAKEFILE_LIST) | awk -F':.*## ' '{printf "  %-10s %s\n", $$1, $$2}'

install: ## Install dependencies exactly as locked
	npm ci --no-fund

lint: ## Check both OpenAPI contracts and their examples
	scripts/check-contracts.sh

test: ## Apply every migration to a throwaway PostgreSQL 18 and check the rules of the model (needs Docker)
	@trap '$(TEST_DB) down --volumes --timeout 1' EXIT && \
	{ $(TEST_DB) up --detach --wait || { $(TEST_DB) logs >&2; exit 1; }; } && \
	$(TEST_DB) exec -T postgres bash /repo/scripts/test-db.sh

audit: ## Fail on high or critical known vulnerabilities
	npm audit --audit-level=high

build: ## Build the application (from step 0.3)
	@echo "Nothing to build before step 0.3 of docs/plan.md"

# The next four targets fail until their step: a success would claim that something was started or checked.
run: ## Start the application locally (from step 0.3)
	@echo "Nothing to run before step 0.3 of docs/plan.md" >&2; exit 1

image: ## Build the container image (from step 0.4)
	@echo "No container image before step 0.4 of docs/plan.md" >&2; exit 1

image-run: image ## Run the image with production-like hardening (from step 0.4)

smoke: image ## Check that the hardened image starts and answers (from step 0.4)

ci: install lint test audit build ## Run the same checks as CI

clean: ## Remove dependencies and build output
	rm -rf node_modules
