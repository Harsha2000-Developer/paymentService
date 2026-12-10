# paymentservice

Payment service for the ecommerce platform. It is internal: nothing outside the cluster calls it.
The checkout saga in orders asks it to authorize or void an order's payment over Kafka, and it
answers on `payments.v1`. Admins can look payments up over HTTP.

| | |
| --- | --- |
| Language / framework | Java 21, Spring Boot 4.2 (virtual threads) |
| Storage | PostgreSQL 17, schema managed by Flyway |
| Messaging | Kafka: idempotent consumer, dead-letter topic, transactional outbox |
| Security | OAuth2 resource server, JWT bearer tokens; no public ingress |
| Ports | 9005 API, 9105 management locally; 8080 and 8081 in containers |

## In plain words

This service **takes payments** for orders. It is internal: customers never call it directly.

- When an order has its stock held, the order service sends an `AuthorizePayment` command. This
  service asks the payment provider to approve the amount and answers with `PaymentAuthorized`
  or `PaymentDeclined`.
- If the order is cancelled later, the order service sends `VoidPayment` and the approved
  payment is cancelled.
- The payment provider here is simulated (`SimulatedPaymentGateway`): it declines any amount over
  the configured limit (5000 by default) and approves the rest. A real provider would replace
  this one class.
- Admins can look up a payment over HTTP.

**A typical command, step by step** (`AuthorizePayment` from Kafka):

1. `PaymentCommandListener` receives the message. `DuplicateEventFilter` skips it if it was
   already handled, and `IncomingEventReader` turns the JSON into a Java object.
2. `PaymentService.authorizePayment` asks the `PaymentGateway`, then saves a `Payment` through
   `PaymentRepository`.
3. It asks `EventPublisher` to send the answer on `payments.v1`. `OutboxToKafkaSender` delivers it.

## How the code is organised

The code is split into layers. Each layer has one job, and a request always passes through them
in the same order:

```
 HTTP request ──▶ controller ──▶ service ──▶ repository ──▶ database
                     │             │
                    dto          model          event/outgoing ──▶ Kafka (tells other services)
                                   ▲
 Kafka ─────────▶ event/incoming ──┘           (hears from other services)
```

| Folder (package) | What it holds | In this service |
| --- | --- | --- |
| `controller` | HTTP endpoints. Reads the request, calls a service, returns the response. | `ApiPaths`, `PaymentController` |
| `dto` | Request and response objects (the JSON shapes of the API). | `PaymentResponse` |
| `service` | Business rules. Decides what is allowed and what happens. | `PaymentGateway`, `PaymentService` |
| `model` | Database tables as Java classes (JPA entities) and simple value types. | `OutboxMessage`, `Payment`, `ProcessedEvent` |
| `repository` | Database access. Spring Data writes the SQL for us. | `OutboxRepository`, `PaymentRepository`, `ProcessedEventRepository` |
| `event/incoming` | Kafka listeners that react to other services' events. | `BadEventException`, `DuplicateEventFilter`, `IncomingEvent`, `IncomingEventPayloads`, `IncomingEventReader`, `PaymentCommandListener` |
| `event/outgoing` | Events this service sends to Kafka, and the outbox that sends them. | `EventPublisher`, `OutboxToKafkaSender`, `PaymentEvents` |
| `event` | Things shared by incoming and outgoing events (topic names, message wrapper). | `EventEnvelope`, `KafkaTopics` |
| `exception` | Error types and the handler that turns them into JSON error responses. | `ApiExceptionHandler`, `BusinessException`, `ConflictException`, `NotFoundException` |
| `security` | Login check (JWT tokens from Keycloak) and roles. | `KeycloakRoleConverter`, `SecurityConfig`, `SecurityErrorHandler` |
| `config` | Settings and Spring setup. | `AppProperties`, `ClockConfig`, `KafkaConsumerConfig`, `KafkaTopicConfig`, `OpenApiConfig` |
| `gateway` | Talks to the outside payment provider (simulated here). | `SimulatedPaymentGateway` |

Shared rules for all layers, checked by `ArchitectureTest` on every build:

- A controller never touches the database or Kafka directly. It always goes through a service.
- Only services and event classes use repositories.
- Models, services and repositories know nothing about HTTP.

**Tools used in the code**

- **DTOs** (Data Transfer Objects) in `dto` are the exact shape of JSON going in and out of the
  API. They are kept separate from the database models in `model`, so the database can change
  without breaking API clients, and clients can never set fields they should not (like `id`).
- **Lombok** writes repetitive Java for us at compile time: `@Getter` creates getter methods,
  `@RequiredArgsConstructor` creates the constructor that Spring uses to inject dependencies,
  `@NoArgsConstructor` creates the empty constructor JPA needs, and `@Slf4j` creates the `log`
  object. Your IDE needs the Lombok plugin (IntelliJ has it built in; for VS Code install
  "Language Support for Java" which includes it).
- **JPA / Hibernate (ORM)** maps each class in `model` marked `@Entity` to a database table, and
  each interface in `repository` gets its queries generated by Spring Data from the method name,
  for example `findByActiveTrue`. Table changes are written as SQL files in
  `src/main/resources/db/migration` and applied by Flyway at startup.
- **SLF4J logging**: every service class logs what it does with `log.info(...)` (normal business
  events such as "Created product ..."), `log.warn(...)` (something unusual but handled) and
  `log.debug(...)` (detail for troubleshooting). With the `local` profile the `com.ecommerce`
  packages log at DEBUG level.

## Words you will see

| Word | Meaning |
| --- | --- |
| Event | A short message saying "this happened", such as `ProductUpdated`. Sent through Kafka so other services can react. |
| Command | A message asking another service to do something, such as `ReserveStock`. The answer comes back as an event. |
| Kafka topic | A named channel for messages, such as `products.v1`. Services publish to it and listen to it. |
| Outbox | A table (`outbox_messages`) where an event is saved in the same database transaction as the change it describes. `OutboxToKafkaSender` then sends it to Kafka every half second. This way an event is never lost and never sent for a change that was rolled back. |
| Duplicate filter | Kafka can deliver the same message twice. `DuplicateEventFilter` remembers handled event IDs in `processed_events` and skips repeats. |
| Copy (`ProductCopy`, `UserCopy`, `CartCopy`) | This service's own small copy of another service's data, kept up to date from that service's events, so it never has to call the other service. |
| Dead-letter topic (`.dlt`) | Where a message goes when it can never be processed (for example broken JSON), so it does not block the messages behind it. |
| Revision / version | A counter that goes up on every change. Used to ignore old messages that arrive late, and to stop two people overwriting each other's changes. |

## Design details (for developers)

```
 payments.commands.v1 ─▶ event/incoming ──▶ PaymentService ──▶ PaymentGateway (simulated)
                            │               │
                        processed_events    ├──▶ payments table
                                            └──▶ outbox ──▶ payments.v1 (replies)
```


**One payment per order.** The payment's ID is the order ID and the order ID is passed to the
gateway as its idempotency key, so an order is never charged twice however often the command is
repeated. A repeated command answers again; the same order with a different amount is refused and
sent to the dead-letter topic.

**Voids.** If checkout gives up (timeout), orders sends `VoidPayment`. An authorized payment is
voided at the gateway. A void that arrives before its authorization is recorded, and the late
authorization is then declined with `PAYMENT_VOIDED` instead of holding the customer's money.

**Simulated gateway.** It approves amounts up to `PAYMENT_APPROVAL_LIMIT` (5000.00 by default)
and declines larger ones with `LIMIT_EXCEEDED`, so the decline path of checkout is easy to try.
A real provider is a new `PaymentGateway` implementation; nothing else changes.

**Card data never reaches this platform.** A real integration would take a token from the
provider's hosted payment page, keeping the services out of PCI DSS card-data scope.

## API

| Method and path | Who | Result |
| --- | --- | --- |
| `GET /api/v1/payments/{orderId}` | `admin` | 200 with amount, status and decline reason; 404 `PAYMENT_NOT_FOUND` |

The gateway reference is never returned.

## Messages

Schemas are in `ecommerce-platform/contracts/events/`.

**Consumed** on `payments.commands.v1`, key = order ID:

| Type | Data | Effect |
| --- | --- | --- |
| `com.ecommerce.payments.AuthorizePayment` | `{orderId, customerId, amount}` | Asks the gateway; answers `PaymentAuthorized` or `PaymentDeclined` |
| `com.ecommerce.payments.VoidPayment` | `{orderId}` | Lifts the hold; answers `PaymentVoided` |

**Published** on `payments.v1`, key = order ID:

| Type | Data |
| --- | --- |
| `com.ecommerce.payments.PaymentAuthorized` | `{orderId, paymentId, amount}` |
| `com.ecommerce.payments.PaymentDeclined` | `{orderId, reason}`; reason `LIMIT_EXCEEDED`, `CARD_DECLINED` or `PAYMENT_VOIDED` |
| `com.ecommerce.payments.PaymentVoided` | `{orderId}` |

Failing commands are retried with backoff; invalid ones go to
`payments.commands.v1.paymentservice.dlt`. Metrics `payments_authorizations_total{outcome}` and
`payments_voids_total` count outcomes.

## Configuration

| Variable | Default | Purpose |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | none | `local`, `dev`, `staging` or `prod` |
| `PORT` / `MANAGEMENT_PORT` | 9005 / 9105 | API and actuator ports |
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/payments` | JDBC URL |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | `payments` / empty | Database credentials (from Secrets Manager in AWS) |
| `DATABASE_POOL_SIZE` | 10 | Hikari pool size |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Kafka brokers |
| `OAUTH2_ISSUER_URI` | `http://localhost:8180/realms/ecommerce` | Token issuer |
| `OAUTH2_AUDIENCE` | `ecommerce-api` | Required `aud` claim |
| `PAYMENT_APPROVAL_LIMIT` | 5000.00 | Largest amount the simulated gateway approves |
| `KAFKA_LISTENER_CONCURRENCY` | 3 | Consumer threads per listener |
| `TRACING_SAMPLING_PROBABILITY` | 0.1 (1.0 local and dev) | Share of requests traced |
| `MANAGEMENT_OPENTELEMETRY_TRACING_EXPORT_OTLP_ENDPOINT` | unset | OTLP traces endpoint |

`app.*` settings (outbox interval, batch size, topic creation) are bound to the validated
`AppProperties` record, so a bad value stops startup. Profiles:

| Profile | Used by | Differences |
| --- | --- | --- |
| `local` | developers, Docker Compose | Creates topics, plain logs, full tracing |
| `test` | integration tests | Testcontainers Postgres and Kafka |
| `dev`, `staging`, `prod` | EKS | MSK over IAM, JSON (ECS) logs, Swagger off in prod |

## How to run

### Tests

```bash
mvn verify
```

Runs unit tests, MVC slice tests, ArchUnit rules and integration tests against real Postgres and
Kafka in Docker (Testcontainers). Without Docker the integration tests are skipped. CI enforces
80% line coverage; the JaCoCo report is in `target/site/jacoco/index.html`.

### Locally with the platform stack

The [ecommerce-platform](../ecommerce-platform) repo starts Postgres, Kafka, Keycloak and all
services with Docker Compose:

```bash
cd ../ecommerce-platform
docker compose up -d
```

To run only this service from your IDE against that stack:

```bash
docker compose -f ../ecommerce-platform/compose.yaml up -d postgres kafka keycloak
SPRING_PROFILES_ACTIVE=local mvn spring-boot:run
```

Get a token for the test user `admin` (password `admin`) and look up an order's payment:

```bash
TOKEN=$(curl -s -d grant_type=password -d client_id=ecommerce-cli -d username=admin -d password=admin \
  http://localhost:8180/realms/ecommerce/protocol/openid-connect/token | jq -r .access_token)
curl -s localhost:9005/api/v1/payments/<order-id> -H "Authorization: Bearer $TOKEN"
```

### Docker image

```bash
docker build -t ecommerce/paymentservice:dev .
```

Multi-stage build on Eclipse Temurin 21; runs as a non-root user with Spring Boot's layered jar.

### Kubernetes

The Helm chart is in `deploy/helm/paymentservice` with values per environment:

```bash
helm upgrade --install paymentservice deploy/helm/paymentservice -n ecommerce \
  -f deploy/helm/paymentservice/values-dev.yaml \
  --set image.tag=<git-sha> \
  --set config.DATABASE_URL=<terraform output database_jdbc_url> \
  --set externalSecret.remoteKey=<terraform output database_secret_arn> \
  --set config.KAFKA_BOOTSTRAP_SERVERS=<platform output msk_bootstrap_brokers_iam> \
  --set config.OAUTH2_ISSUER_URI=<issuer>
```

It deploys the service with probes, resource limits, a read-only root file system, an HPA, a
PodDisruptionBudget, a NetworkPolicy, a ServiceMonitor for Prometheus, no Ingress (the service is internal), and an ExternalSecret that copies the database credentials from Secrets Manager.
CI normally does this; see below.

### AWS infrastructure (Terraform)

`infra/terraform` creates what this service owns. Shared infrastructure (VPC, EKS, MSK, ingress
controller, External Secrets) comes from `ecommerce-platform`.

| Stack | Creates |
| --- | --- |
| `envs/shared` | ECR repository (immutable tags, scan on push) |
| `envs/dev`, `staging`, `prod` | RDS Postgres 17 (encrypted, SSL only, managed password, Multi-AZ in prod), `payments.v1` topic, dead-letter topic, IAM role (read `payments.commands.v1`) for the pods bound with EKS Pod Identity |

```bash
cp infra/terraform/envs/backend.hcl.example infra/terraform/envs/backend.hcl   # fill in the bucket
cd infra/terraform/envs/dev
terraform init -backend-config=../backend.hcl
terraform plan -var state_bucket=<bucket>
```

## CI/CD

`.github/workflows/ci.yml` calls the shared pipeline in `ecommerce-platform`: build and test,
CodeQL, dependency and image scans, Helm lint, Terraform checks and plan on pull requests; on
`main` it pushes the image to ECR and deploys to dev, then to staging and prod after approval in
GitHub environments.
