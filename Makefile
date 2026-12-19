# Works with Docker or Podman: whichever is installed runs the compose file.
CONTAINER := $(shell command -v docker >/dev/null 2>&1 && echo docker || echo podman)
COMPOSE := $(CONTAINER) compose

.PHONY: up down check sim

up: ## Start the local PostgreSQL
	$(COMPOSE) up -d

down: ## Stop the local PostgreSQL
	$(COMPOSE) down

check: ## Format, static analysis and tests (the same gate as the CI)
	./gradlew check

sim: ## Run the simulator (the module gets its entry point in the simulator milestone)
	./gradlew :simulator:run
