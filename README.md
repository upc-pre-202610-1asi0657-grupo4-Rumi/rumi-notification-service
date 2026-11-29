# rumi-notification-service

Alerts & Notification service of **Rumi**, the structural monitoring platform by Kuntur Labs.

| | |
|---|---|
| Bounded context | Alerts & Notification |
| Port | `8085` |
| Gateway routes | `/api/v1/alerts/**` (any valid token), `/api/v1/thresholds/**` (ADMINISTRATOR only) |
| Base package | `com.rumi.notification` |
| Database | `notificationsdb` (PostgreSQL) |

## Purpose

Raises and stores the alerts of a building:

- **Seismic risk alerts (US14, US16).** When Seismic Correlation calculates a risk index, the RabbitMQ
  listener calls `createAlertFromRisk`. The alert keeps the risk level as its severity. A `CRITICAL` risk
  sets `evacuationRequired = true`, which tells the apps to show the building's evacuation plan (US16).
- **Threshold alerts (US15).** The administrator configures a warning and a critical value for each
  sensor. A reading at or above the warning value raises a `HIGH` alert; at or above the critical value, a
  `CRITICAL` alert. A sensor does not raise a new alert while it has one that is not resolved.

An alert moves from `OPEN` to `ACKNOWLEDGED` to `RESOLVED`.

New `HIGH` and `CRITICAL` alerts are also **emailed** to the residents and the administrator of the building
(see "Correos de alerta").

### Alert wording

Rumi **does not order evacuations** from risk levels or thresholds. Every message, in Spanish for the
residents, reports an *anomaly* with its source and when it was detected, and refers them to the building's
plan and to the authorities. Rumi complements SASPe; it is not an official alert.

| Alert | Message (example) |
|---|---|
| Seismic `CRITICAL` / `HIGH` | Anomalía estructural crítica detectada tras un sismo. Fuente: reporte del IGP (evento `<id>`) y sensores del edificio. Detectado: 30/10/2026 09:32 (hora de Lima). Siga el plan de evacuación de su edificio y las indicaciones de las autoridades. Rumi complementa al SASPe; no es una alerta oficial. |
| Seismic `MEDIUM` | … Se recomienda inspeccionar las zonas afectadas. Siga el plan de su edificio y las indicaciones de las autoridades. |
| Seismic `LOW` | … Manténgase atento a las indicaciones de las autoridades. |
| Threshold | Anomalía detectada por el sensor `<id>` en la zona FLOOR-3-NORTH: lectura 0,120 sobre el umbral crítico 0,100. Detectado: … (hora de Lima). Siga el plan de su edificio y las indicaciones de las autoridades. |

"Detectado" is when Rumi analysed the risk or recorded the reading, not when the earthquake happened.
`evacuationRequired` keeps its name and column (no migration): it is `true` for a `CRITICAL` seismic risk
and means "show the building's evacuation plan". Alerts stored before this change keep their old text.

Risk trend alerts (US27) and push delivery are planned for later sprints.

## Endpoints

| Verb | Path | Description | Who | Request | Response | User story |
|---|---|---|---|---|---|---|
| GET | `/api/v1/alerts?buildingId={id}&status={status}` | List the alerts of a building, newest first; `status` is optional | administrator or resident of the building | none | `200` `AlertResponse[]` | US14, US15, US16 |
| GET | `/api/v1/alerts/{alertId}` | Get one alert with its instructions | administrator or resident of the building | none | `200` `AlertResponse` | US14, US16 |
| PATCH | `/api/v1/alerts/{alertId}/acknowledge` | Acknowledge an `OPEN` alert | administrator of the building | none (`X-User-Id` from the gateway) | `200` `AlertResponse` | US14 |
| PATCH | `/api/v1/alerts/{alertId}/resolve` | Resolve an `OPEN` or `ACKNOWLEDGED` alert | administrator of the building | none | `200` `AlertResponse` | US14, US15 |
| PUT | `/api/v1/thresholds/{sensorId}` | Create or change the threshold of a sensor | administrator of the building | `ThresholdRequest` | `200` `ThresholdResponse` | US15 |
| GET | `/api/v1/thresholds/{sensorId}` | Get the threshold of a sensor | administrator of the building | none | `200` `ThresholdResponse` | US15 |
| GET | `/api/v1/thresholds?buildingId={id}` | List the thresholds of a building | administrator of the building | none | `200` `ThresholdResponse[]` | US15 |

Implemented functional endpoints: 7.

Errors follow RFC 7807 (`application/problem+json`): `400` invalid input, `401` no user identity from the
gateway, `403` the building is not in the token or the action is for its administrator, `404` unknown alert
or threshold, `409` the alert is not in a state that allows the change.

Only with the `dev` profile, two more endpoints raise alerts by hand while the messaging listeners are
not running. They are not counted as functional endpoints:

| Verb | Path | Description |
|---|---|---|
| POST | `/api/v1/alerts/simulations/risk` | Simulate a risk index (`201` with the alert) |
| POST | `/api/v1/alerts/simulations/readings` | Simulate a sensor reading (`201` with the alert, or `204` if no alert is raised) |

The skeleton endpoint `GET /api/v1/alerts/health` is still available.

### Access rules

The gateway validates the JWT and forwards `X-User-Id`, `X-Role` and `X-Building-Id` (comma-separated),
after removing any of these headers sent by the client. This service checks building membership for every
role, as defense in depth:

- A request without `X-User-Id` or `X-Role` did not go through the gateway and gets `401`.
- Only `ADMINISTRATOR` and `RESIDENT` reach a building, and only the buildings of their token (`403`
  otherwise). Any other role gets `403`; platform roles do not exist yet.
- Acknowledging or resolving an alert and managing thresholds are for the `ADMINISTRATOR` of the building;
  a `RESIDENT` gets `403`.

The `buildingIds` claim comes from IAM. Linking users to their buildings in IAM is still pending: until it
is done, the tokens carry an empty list and every building request through the gateway gets `403`.

To call the service directly (Swagger UI, Postman), send the three headers yourself, for example
`X-User-Id: c1d2e3f4-a5b6-4c7d-8e9f-0a1b2c3d4e5f`, `X-Role: ADMINISTRATOR` and
`X-Building-Id: 7a9b3c1d-2e4f-4b6a-8c0d-1e2f3a4b5c6d` (the sample building of the `dev` profile).

### Example

```json
{
  "id": "6f1d2c3b-4a5e-4f6d-8c7b-9a0e1f2d3c4b",
  "buildingId": "7a9b3c1d-2e4f-4b6a-8c0d-1e2f3a4b5c6d",
  "type": "SEISMIC_RISK",
  "severity": "CRITICAL",
  "status": "OPEN",
  "title": "Anomalía estructural crítica tras un sismo",
  "message": "Anomalía estructural crítica detectada tras un sismo. Fuente: reporte del IGP (evento 9e8d7c6b-5a4f-4e3d-b2c1-0a9f8e7d6c5b) y sensores del edificio. Detectado: 30/10/2026 09:32 (hora de Lima). Siga el plan de evacuación de su edificio y las indicaciones de las autoridades. Rumi complementa al SASPe; no es una alerta oficial.",
  "evacuationRequired": true,
  "riskIndexId": "4d2b8f6e-1a3c-4e5d-9f7b-2c4a6e8d0f13",
  "seismicEventId": "9e8d7c6b-5a4f-4e3d-b2c1-0a9f8e7d6c5b",
  "sensorId": null,
  "zone": null,
  "measuredValue": null,
  "occurredAt": "2026-10-30T14:32:00Z",
  "createdAt": "2026-10-30T14:32:04Z",
  "acknowledgedAt": null,
  "acknowledgedBy": null,
  "resolvedAt": null
}
```

## Contract for the risk event listener

The RabbitMQ listener of the risk event calls one method of the application layer:

```java
Alert alertService.createAlertFromRisk(new CreateAlertFromRiskCommand(
        buildingId,      // UUID, required
        riskIndexId,     // UUID, required: identifies the risk index
        seismicEventId,  // UUID, required
        riskLevel,       // "LOW", "MEDIUM", "HIGH" or "CRITICAL"
        calculatedAt));  // Instant, required
```

- The method is **idempotent by `riskIndexId`**. If the broker redelivers the message, the alert already raised is
  returned and no duplicate is created.
- An unknown risk level throws `IllegalArgumentException` and nothing is saved. The listener should reject
  the message without requeueing it.

The listener consumes this event from RabbitMQ. Seismic Correlation does not publish it yet.

- Exchange: `rumi.seismic-correlation.events` (topic, durable)
- Queue: `rumi.notification.correlated-seismic-event-created` (durable)
- Routing key: `seismic-correlation.event.correlated`
- Connection: `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USERNAME` and `RABBITMQ_PASSWORD`

```json
{ "buildingId": "...", "riskIndexId": "...", "seismicEventId": "...", "riskLevel": "HIGH", "calculatedAt": "2026-10-30T15:30:00Z" }
```

Sensor readings follow the same pattern with `evaluateReading(EvaluateReadingCommand)`.

## Correos de alerta

Each new `HIGH` or `CRITICAL` alert is emailed once to every member of its building: the residents and the
administrator (task 2 of EmailSender). `MEDIUM` and `LOW` alerts stay in the app only. **The email is the backup
channel; the fast channel for QA-01 is push (T7, Firebase Cloud Messaging), which will reuse the same dispatches.**

### Who gets them: `AlertContactChanged` from IAM

rumi-iam-service publishes the contact of a user when a building is added to it (`BuildingRegistered`,
`ResidentJoinedBuilding`): its email and **all** its buildings. Notification keeps it in `alert_recipients`.

| | |
|---|---|
| Exchange | `rumi.iam.events` (topic, durable). **Notification declares it too**, with the same parameters as IAM, so the services start in any order |
| Queue | `rumi.notification.alert-contact-changed`, bound with `iam.alert-contact.changed` |
| Dead letters | `rumi.notification.alert-contact-changed.dlq`, **`x-message-ttl` = 7 days** (a message may carry an email) |
| Retries | 3 attempts (1 s, 2 s), then the dead letter queue; a malformed message goes there at once |

```json
{"eventId":"…","userId":"…","buildingIds":["7a9b3c1d-2e4f-4b6a-8c0d-1e2f3a4b5c6d"],"email":"ana.torres@rumi.pe",
 "occurredAt":"2026-11-28T06:00:00Z"}
```

- **Snapshot:** the event replaces every row of the user in `alert_recipients` (one per building). A building no
  longer listed is deleted; `buildingIds: []` (with `email: null`) deletes every row of the user.
- **Idempotent and ordered:** `alert_contact_versions` keeps the `occurredAt` of the last event applied per user.
  An event that is not newer (the same one delivered again, or an older one that arrives late after a retry) is
  discarded. That table holds only the user id, so the order holds even after all the rows of a user are gone.
- Today IAM publishes it when a user joins a building. When IAM can change an email (with Cognito) or remove a
  resident from a building (`ResidentLeftBuilding`), it publishes the same event and nothing changes here.

### How an alert becomes an email

1. `createAlertFromRisk` or `evaluateReading` raises a new alert. In **the same transaction**,
   `AlertDispatchPlanner` stores one `PENDING` row per recipient of the building in `alert_dispatches`
   (channel `EMAIL`). A redelivered risk event returns the alert already raised and plans nothing.
2. `AlertDispatchService`, run by a scheduler every `rumi.alerts.dispatch.interval`, locks up to
   `rumi.alerts.dispatch.batch-size` due rows with `FOR UPDATE SKIP LOCKED` (several instances never take the same
   row), reads the **current** address in `alert_recipients`, writes the email and sends it through `EmailSender`.
3. The outcome stays on the row:

   | Outcome | Status | Retry |
   |---|---|---|
   | The provider took it | `SENT` (`sent_at`, `provider_message_id`) | — |
   | Transient (no connection, SMTP 4xx, SES throttling or 5xx) | `PENDING` | Yes: 5 s, 10 s, 20 s… up to 5 min, 5 attempts, then `FAILED` |
   | Permanent (rejected address, unverified sender, suspended account) | `FAILED` | No |
   | Unknown (timeout after sending: SES may have it) | `UNKNOWN` | No, so the email never goes twice |
   | The user is no longer in the building | `SKIPPED` | — |
   | Still pending 1 h after the alert (`rumi.alerts.email.max-delay`) | `SKIPPED` (expired) | — |

   An emergency email that arrives hours late confuses more than it helps; the alert stays in the app.
4. **Idempotency:** `UNIQUE (alert_id, user_id, channel)`; the provider gets the key `alert:<alert id>:<user id>`
   (an SES message tag). If the process stops after sending and before the commit, that email can go again (at
   least once); if it stops before sending, the row is still `PENDING` and goes out when the service is back.

### The email

Spanish templates in `src/main/resources/email/alert.html` and `alert.txt`:

- Subject: `[Rumi] Alerta CRÍTICA: <title of the alert>` (`ALTA` for `HIGH`).
- Body: the title and the message of the alert (they already carry the source and the time and never order an
  evacuation), "Detectado por Rumi: <dd/MM/yyyy HH:mm> (hora de Lima)", a button to
  `<ALERT_APP_URL>/<alert id>`, and the fixed notice "Rumi complementa al SASPe; no es una alerta oficial. Ante un
  sismo, siga el plan de su edificio y las indicaciones de las autoridades."
- Footer (Ley 29733): "Recibes este correo porque eres miembro de este edificio en Rumi. Tu correo se usa solo
  para enviarte alertas de seguridad."
- Neither the address nor the name of the user is in the body. Notification does not know the name of the
  building, so the email says "tu edificio".

### Capacity

The pace is configurable: `rumi.alerts.dispatch.batch-size` (`ALERT_DISPATCH_BATCH_SIZE`, default 20) and
`rumi.alerts.dispatch.interval` (`ALERT_DISPATCH_INTERVAL`, default `PT1S`).

Estimate for a strong earthquake: 200 buildings × ~40 residents ≈ **8 000 emails**. At 20 emails per second that
is **about 7 minutes** for the last one. Two things lower the real rate:

- The emails of one run go one after the other, so a run also lasts as long as the provider takes to answer
  (SES usually answers in tens of milliseconds; a slow SMTP server makes runs longer). More instances of the
  service share the work (`SKIP LOCKED`).
- **The sending rate of SES depends on the account:** 1 email per second (and 200 per day) in the sandbox; in
  production, the quota AWS grants to the account (it grows on request). Above it SES answers with throttling,
  which is retried with backoff. Set `batch-size` and `interval` to that quota.

That is why the email is the backup channel. QA-01 is met with push (T7); the email reaches whoever has no app.

### QA-01: delivery times

`alert_dispatches` keeps when each dispatch was planned and sent. Delivery time per channel (p50 and p95):

```sql
SELECT d.channel,
       count(*) FILTER (WHERE d.status = 'SENT')  AS sent,
       count(*) FILTER (WHERE d.status <> 'SENT') AS not_sent,
       percentile_cont(0.5)  WITHIN GROUP (ORDER BY extract(epoch FROM d.sent_at - a.created_at)) AS p50_seconds,
       percentile_cont(0.95) WITHIN GROUP (ORDER BY extract(epoch FROM d.sent_at - a.created_at)) AS p95_seconds
FROM alert_dispatches d JOIN alerts a ON a.id = d.alert_id
GROUP BY d.channel;
```

### Datos personales (Ley 29733)

| Measure | How |
|---|---|
| Single purpose | `alert_recipients` is read only by the alert dispatcher. No endpoint returns it |
| Minimization | Only `user_id`, `building_id` and `email`. `alert_dispatches` and `alert_contact_versions` hold no address. An event without buildings has no email |
| Never in logs | Logs carry the user id and the masked address (`l***@rumi.pe`); `EmailMessage`, `AlertRecipient`, the command and the message mask it in `toString` |
| 7 days in the dead letter queue | `x-message-ttl` on `rumi.notification.alert-contact-changed.dlq` (IAM deletes its outbox rows after 7 days too) |
| Deletion | A newer `AlertContactChanged` with fewer buildings deletes their rows. Leaving a building deletes them once `ResidentLeftBuilding` exists (pending) |

Pending, outside this service: telling users in the privacy policy that their email is used for safety alerts, and
deciding with legal advice whether alert emails need an opt-out.

## Integración con Amazon SES

Notification has its own copy of the port `EmailSender` and of its adapters (the same as rumi-iam-service, copied
instead of shared so that each service deploys on its own). Idempotency and retries are not in the adapters but in
`alert_dispatches` (see above).

| Provider (`EMAIL_PROVIDER`) | Use | Adapter |
|---|---|---|
| `fake` | **Default** of the app and of the tests. Nothing leaves the process; the log says the email was "sent", with its key and the masked recipient | `FakeEmailSender` |
| `smtp` | Local development with **Mailpit** (the default of the Compose stack); read the emails at <http://127.0.0.1:8025> | `SmtpEmailSender` |
| `ses` | Amazon SES v2 (`SesV2Client`, `us-east-1`) | `SesEmailSender` |

### How to turn it on

```sh
EMAIL_PROVIDER=ses EMAIL_FROM="Rumi <alertas@your-verified-domain>" AWS_REGION=us-east-1 ./mvnw spring-boot:run
```

| Variable | Default | Effect |
|---|---|---|
| `EMAIL_PROVIDER` | `fake` | `fake`, `smtp` or `ses` |
| `EMAIL_FROM` | `Rumi <no-reply@rumi.local>` | Sender; with SES a **verified identity** |
| `AWS_REGION` | `us-east-1` | Region of SES |
| `SES_CONFIGURATION_SET` | empty | Optional configuration set (bounces and complaints) |
| `SMTP_HOST` / `SMTP_PORT` | `localhost` / `1025` | SMTP server (Mailpit) |
| `ALERT_APP_URL` | `http://localhost:4200/alerts` | Page of the frontend that shows an alert |
| `ALERT_EMAIL_MIN_SEVERITY` | `HIGH` | Lowest severity that is emailed |
| `ALERT_EMAIL_MAX_DELAY` | `PT1H` | A pending email older than this is skipped |
| `ALERT_DISPATCH_ENABLED` | `true` | Runs the scheduled dispatcher |
| `ALERT_DISPATCH_INTERVAL` / `ALERT_DISPATCH_BATCH_SIZE` | `PT1S` / `20` | Pace of the dispatcher (see "Capacity") |

**Credentials never go in the code, in `application.yml` or in `.env.example`.** The SES client takes them from the
default AWS chain: on the EC2 of the demo, the role of the instance (with IMDSv2, hop limit 2 so the container
reaches it); locally, `AWS_PROFILE` or the variables of the shell. The role needs only `ses:SendEmail` on the
verified identity. Timeouts: 5 s per attempt, 10 s per call, no SDK retries.

### SES sandbox and limits

- In the sandbox the sender **and every recipient** must be verified, with at most 200 emails per day and 1 per
  second: only the team's addresses receive alerts. A dispatch to an unverified address ends `FAILED`
  (`MessageRejected`). Request production access before a real pilot.
- No bounce or complaint handling yet (configuration set + SNS, pending).
- SES has no idempotency key: an `UNKNOWN` dispatch is not retried.
- Cost: about USD 0.10 per 1 000 emails; the 8 000 emails of the estimate above cost about USD 0.80.

### How to test it

- Unit tests: `AlertDispatchServiceTest` (every outcome, backoff, expiry, batch size), `AlertApplicationServiceTest`
  (which alerts plan emails, no duplicates), `AlertContactApplicationServiceTest`, `TemplateAlertEmailComposerTest`,
  `SesEmailSenderTest`, `SmtpEmailSenderTest` (GreenMail in process).
- `AlertContactChangedSubscriberIntegrationTest` (RabbitMQ and PostgreSQL in Testcontainers): duplicates, deletion,
  dead letters, the 7-day TTL and no address in the logs.
- `AlertEmailIntegrationTest`: contacts and a risk event by RabbitMQ, PostgreSQL and GreenMail; one email per
  member, none for a redelivery or a `MEDIUM` alert.
- `AlertDispatchLockingIntegrationTest`: two dispatchers at once on PostgreSQL never send the same email.
- With Mailpit: `rumi-backend/deploy/scripts/e2e-alert-email.sh` (see the deploy README).
- With SES (sandbox): verify the sender and your address, use that address in IAM, raise a `CRITICAL` alert and
  check `SELECT status, provider_message_id FROM alert_dispatches`.

### Databases created before this change

```sql
CREATE TABLE alert_recipients (
    user_id     uuid         NOT NULL,
    building_id uuid         NOT NULL,
    email       varchar(254) NOT NULL,
    PRIMARY KEY (user_id, building_id)
);
CREATE TABLE alert_contact_versions (
    user_id          uuid      PRIMARY KEY,
    last_event_id    uuid      NOT NULL,
    last_occurred_at timestamp NOT NULL
);
CREATE TABLE alert_dispatches (
    id                  uuid         PRIMARY KEY,
    alert_id            uuid         NOT NULL REFERENCES alerts (id),
    building_id         uuid         NOT NULL,
    user_id             uuid         NOT NULL,
    channel             varchar(10)  NOT NULL CHECK (channel IN ('EMAIL')),
    status              varchar(10)  NOT NULL CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'UNKNOWN', 'SKIPPED')),
    attempts            integer      NOT NULL,
    next_attempt_at     timestamp    NOT NULL,
    provider_message_id varchar(200),
    last_error          varchar(200),
    created_at          timestamp    NOT NULL,
    sent_at             timestamp,
    UNIQUE (alert_id, user_id, channel)
);
CREATE INDEX alert_recipients_building_id_idx ON alert_recipients (building_id);
CREATE INDEX alert_dispatches_pending_idx ON alert_dispatches (next_attempt_at) WHERE status = 'PENDING';
```

Existing users get their contact from IAM with the backfill of the IAM README ("Databases created before this
change").

## API documentation

- Swagger UI: <http://localhost:8085/swagger-ui.html>
- OpenAPI spec: <http://localhost:8085/v3/api-docs>
- Exported spec: [`docs/openapi.json`](docs/openapi.json)

To export the spec again, start the service with the `dev` profile and run:

```sh
curl -s http://localhost:8085/v3/api-docs | python3 -m json.tool > docs/openapi.json
```

## Run

The repository includes the Maven wrapper, so only JDK 21 is required. Use `mvnw.cmd` on Windows.

### Development profile (no external infrastructure)

```sh
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

The `dev` profile uses an in-memory H2 database. It loads sample data with the fixed identifiers shared
by the other Rumi services:

| Resource | Id | Data |
|---|---|---|
| Building | `7a9b3c1d-2e4f-4b6a-8c0d-1e2f3a4b5c6d` | Torre Miraflores |
| Sensor threshold | `5d1c2f0e-8f4a-4a53-9a7e-0f3b1c9d7a11` | warning `0.05`, critical `0.10` |
| Alert | `0b7e4c2a-9d1f-4e3b-8a6c-5f2d1e0c9b8a` | `SEISMIC_RISK`, `MEDIUM`, `OPEN` |

```sh
curl "http://localhost:8085/api/v1/alerts?buildingId=7a9b3c1d-2e4f-4b6a-8c0d-1e2f3a4b5c6d"
```

### Default profile (PostgreSQL)

Create the database and its tables with [`docs/schema.sql`](docs/schema.sql). Hibernate runs with
`ddl-auto=validate`, so the tables must exist.

```sh
./mvnw spring-boot:run
```

| Variable | Default |
|---|---|
| `SERVER_PORT` | `8085` |
| `NOTIFICATION_DB_URL` | `jdbc:postgresql://localhost:5432/notificationsdb` |
| `NOTIFICATION_DB_USERNAME` | `postgres` |
| `NOTIFICATION_DB_PASSWORD` | `postgres` |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` | `localhost` / `5672` |
| `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` | `guest` / `guest` |
| `EMAIL_*`, `SMTP_*`, `AWS_REGION`, `SES_CONFIGURATION_SET`, `ALERT_*` | see "Integración con Amazon SES" |

With Docker Compose (`rumi-backend/deploy`), the `postgres` container creates `notificationsdb` and its
tables on first start.

## Test

```sh
./mvnw test
```

- Unit tests (domain, application, web, persistence on in-memory H2) need no infrastructure.
- `NotificationServiceApplicationTest` starts the service with the `dev` profile and runs the whole flow.
- The Cucumber suite (`src/test/resources/com/rumi/notification/alerts.feature`) runs against a real
  PostgreSQL started with Testcontainers, so **Docker must be running**. The tables come from
  `docs/schema.sql` and Hibernate validates them.
- The alert email tests start their own RabbitMQ and PostgreSQL containers and an in-process SMTP server
  (GreenMail); no test sends a real email.

## Structure

```
com.rumi.notification
├── application                  use cases (AlertApplicationService, AlertContactApplicationService), their commands,
│                                the planner and the dispatcher of the alert emails, AlertEmailPolicy
├── domain
│   ├── model                    Alert, SensorThreshold, AlertRecipient, AlertDispatch and their enums
│   ├── repository               repository ports
│   └── service                  EmailSender port, EmailMessage, EmailSendException, AlertEmailComposer
└── infrastructure
    ├── config                   Clock
    ├── email                    fake, SMTP and SES adapters, templates, alert email configuration, scheduler
    ├── messaging                RabbitMQ: risk event listener, AlertContactChanged listener, queues
    ├── persistence              JPA entities and repository adapters
    ├── seed                     sample data of the dev profile
    └── web                      controllers, DTOs, error handling and OpenAPI examples
```
