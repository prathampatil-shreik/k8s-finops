.PHONY: build up down logs test clean ps

## Build all Docker images
build:
	docker compose build

## Start the full stack (builds if images don't exist)
up:
	docker compose up --build -d

## Stop and remove containers (keeps volumes)
down:
	docker compose down

## Tail logs from all services
logs:
	docker compose logs -f

## Tail logs for a specific service: make logs-api
logs-%:
	docker compose logs -f $*

## Run API unit + controller tests (no Docker needed)
test-api:
	cd app/api && mvn test -Dtest="TaskServiceTest,TaskControllerTest" -B --no-transfer-progress

## Run worker unit tests
test-worker:
	cd app/worker && mvn test -Dtest="TaskProcessorServiceTest" -B --no-transfer-progress

## Run all unit tests across both services
test: test-api test-worker

## Run Redis integration tests (requires Docker)
test-integration:
	cd app/api && mvn test -Dtest="TaskRepositoryIntegrationTest" -B --no-transfer-progress

## Build JARs without tests
package:
	cd app/api    && mvn package -DskipTests -B --no-transfer-progress
	cd app/worker && mvn package -DskipTests -B --no-transfer-progress

## Show running containers
ps:
	docker compose ps

## Remove containers, volumes, and built images
clean:
	docker compose down -v --rmi local
	cd app/api    && mvn clean -B --no-transfer-progress
	cd app/worker && mvn clean -B --no-transfer-progress
