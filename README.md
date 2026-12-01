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

New `HIGH` and `CRITICAL` alerts are also **pushed** to every device and **emailed** to the residents and the
administrator of the building (see "Correos de alerta" and "Integración con Firebase Cloud Messaging"). `CRITICAL`
alerts also go by **SMS** to the members who consented to it (see "Integración con AWS End User Messaging SMS").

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
| POST | `/api/v1/platform/communications/sms/preview` | Preview a platform SMS of a closed template | `PLATFORM_ADMIN` | `PlatformSmsPreviewRequest` | `201` `PlatformSmsPreviewResponse` | T10e |
| POST | `/api/v1/platform/communications/sms` | Send a previewed platform SMS | `PLATFORM_ADMIN` | `PlatformSmsSendRequest` | `202` `PlatformSmsSendResponse` | T10e |

Implemented functional endpoints: 9.

Errors follow RFC 7807 (`application/problem+json`): `400` invalid input, `401` no user identity from the
gateway, `403` the building of the request is not in the token or the action is for its administrator, `404` unknown
alert or threshold, or one of another building, `409` the alert is not in a state that allows the change.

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
- An alert or a threshold found by its id (`/alerts/{alertId}`, `/thresholds/{sensorId}`) whose building is not in
  the token answers `404`, as if it did not exist (T11; it used to be `403`, which told that it existed). Configuring
  the threshold of a sensor that already has one in another building is `404` too (it used to be `400` naming that
  building).
- Acknowledging or resolving an alert and managing thresholds are for the `ADMINISTRATOR` of the building;
  a `RESIDENT` gets `403`.

The `buildingIds` claim comes from IAM (`user_building_ids`, filled from the events of Building); after registering a
building or joining one, the frontend reissues the token (`POST /api/v1/users/me/token`).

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
channel; the fast channel for QA-01 is push (T7, see "Integración con Firebase Cloud Messaging"), on the same
dispatches.**

### Who gets them: `AlertContactChanged` from IAM

rumi-iam-service publishes the contact of a user when a building is added to it (`BuildingRegistered`,
`ResidentJoinedBuilding`) and when its devices change: its email, its devices and **all** its buildings.
Notification keeps them in `alert_recipients` and `alert_devices`.

| | |
|---|---|
| Exchange | `rumi.iam.events` (topic, durable). **Notification declares it too**, with the same parameters as IAM, so the services start in any order |
| Queue | `rumi.notification.alert-contact-changed`, bound with `iam.alert-contact.changed` |
| Dead letters | `rumi.notification.alert-contact-changed.dlq`, **`x-message-ttl` = 7 days** (a message may carry an email and device tokens) |
| Retries | 3 attempts (1 s, 2 s), then the dead letter queue; a malformed message goes there at once |

```json
{"eventId":"…","userId":"…","buildingIds":["7a9b3c1d-2e4f-4b6a-8c0d-1e2f3a4b5c6d"],"email":"ana.torres@rumi.pe",
 "devices":[{"token":"<Firebase token>","platform":"WEB","updatedAt":"2026-11-28T05:59:00Z"}],
 "occurredAt":"2026-11-28T06:00:00Z"}
```

- **Snapshot:** the event replaces every row of the user in `alert_recipients` (one per building) and in
  `alert_devices`. A building or a device no longer listed is deleted; `buildingIds: []` (with `email: null`)
  deletes every row of the user. An event without `devices` (published before T7) leaves the devices as they are.
- **A token that moved between users** (the phone changed account) goes to the new owner only if its `updatedAt` is
  not older than the stored one, so a late event of the previous owner cannot take it back.
- **Idempotent and ordered:** `alert_contact_versions` keeps the `occurredAt` of the last event applied per user.
  An event that is not newer (the same one delivered again, or an older one that arrives late after a retry) is
  discarded. That table holds only the user id, so the order holds even after all the rows of a user are gone.
- Today IAM publishes it when a user joins a building or registers a device (new, moved or with another
  platform). When IAM can change an email (with Cognito), remove a resident from a building
  (`ResidentLeftBuilding`) or delete a device at sign-out, it publishes the same event and nothing changes here.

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
4. **Idempotency:** `UNIQUE (alert_id, user_id, channel, device_id)`; the provider gets the key
   `alert:<alert id>:<user id>` (an SES message tag). If the process stops after sending and before the commit, that email can go again (at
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

That is why the email is the backup channel. QA-01 is met with push, which has its own dispatcher (500 ms, batches
of 100, see "Integración con Firebase Cloud Messaging"); the email reaches whoever has no app.

### QA-01: delivery times

`alert_dispatches` keeps when each dispatch was planned and sent. Delivery time per channel (p50 and p95). For
`PUSH`, `sent_at` is when FCM accepted the message, not when the phone showed it (a receipt from the frontend is in
the backlog):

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
| Single purpose | `alert_recipients` and `alert_devices` are read only by the alert dispatchers. No endpoint returns them |
| Minimization | Only `user_id`, `building_id`, `email` and the alert phone (only while the user consents to SMS); for devices, `user_id`, token, platform and `updated_at`. `alert_dispatches` and `alert_contact_versions` hold no address, no phone and no token. An event without buildings has no email, no phone and no devices |
| Never in logs | Logs carry the user id, the masked address (`l***@rumi.pe`), the masked phone (`+51******321`) and the last 6 characters of a token (`…ABC123`); every message, command and record masks them in `toString` |
| 7 days in the dead letter queue | `x-message-ttl` on `rumi.notification.alert-contact-changed.dlq` (IAM deletes its outbox rows after 7 days too) |
| Deletion | A newer `AlertContactChanged` with fewer buildings or devices, or without the phone (consent withdrawn), deletes them; a device FCM rejects is deleted. Leaving a building deletes them once `ResidentLeftBuilding` exists (pending) |

Pending, outside this service: telling users in the privacy policy that their email is used for safety alerts, and
deciding with legal advice whether alert emails need an opt-out.

## Integración con Firebase Cloud Messaging

Each new `HIGH` or `CRITICAL` alert is pushed once to **every device** of every member of the building (T7). Push is
the fast channel of QA-01; the email is the backup.

### How it works

- Port `PushGatewayClient` (`domain/service`), adapters in `infrastructure/push`, selected with
  `rumi.push.provider` (`PUSH_PROVIDER`):

  | Provider | Use | Adapter |
  |---|---|---|
  | `fake` | **Default**, also when `PUSH_PROVIDER` is empty. Nothing leaves the process; the log says the push was "sent", with its key and the last characters of the token | `FakePushGatewayClient` |
  | `fcm` | **FCM HTTP v1**: `POST https://fcm.googleapis.com/v1/projects/<project>/messages:send`, one request per device. The legacy API is never used | `FcmPushGatewayClient` |

- The OAuth 2.0 access token comes from the service account with `google-auth-library` (scope
  `firebase.messaging`), which caches and refreshes it. There is no Firebase Admin SDK (it would bring Firestore,
  Storage and gRPC). Timeouts: 3 s to connect, 5 s for the answer.
- Devices come from IAM in `AlertContactChanged` (`alert_devices`, see "Correos de alerta").
- `AlertDispatchPlanner` stores one `PUSH` dispatch **per device** (`alert_dispatches.device_id`) in the transaction
  that raises the alert. A dispatcher of its own (`rumi.alerts.dispatch.push.*`: every 500 ms, batches of 100) sends
  them apart from the emails, on a second scheduler thread: thousands of emails waiting never delay a push.
- The message: title `Rumi · Alerta CRÍTICA` (`ALTA` for `HIGH`); body: the title of the alert + "Siga el plan de su
  edificio y las indicaciones de las autoridades. Rumi complementa al SASPe."; data `alertId`, `buildingId`,
  `severity`, `type` and `link`. High priority for Android and APNs; for web push `Urgency: high`, `TTL` (the time
  left until the alert expires, so it never arrives more than 1 h late) and `fcm_options.link` to the alert. **FCM
  only accepts HTTPS links for web push**: with `http://localhost` the link travels only in `data`.
- Outcomes:

  | FCM answer | Status | Device |
  |---|---|---|
  | 200 | `SENT` (`provider_message_id` = message name) | — |
  | `UNREGISTERED` (404), `SENDER_ID_MISMATCH` (403), `INVALID_ARGUMENT` about the registration token | `FAILED` | **forgotten** (deleted from `alert_devices`) |
  | Other `INVALID_ARGUMENT`, `THIRD_PARTY_AUTH_ERROR`, `PERMISSION_DENIED` | `FAILED` | kept |
  | `QUOTA_EXCEEDED` (429), `UNAVAILABLE` (503), `INTERNAL` (500), expired access token, no connection | `PENDING`: 2 s, 4 s… up to 1 min, at least the `Retry-After` of FCM; 5 attempts | kept |
  | Timeout after sending | `UNKNOWN`, not retried (FCM has no idempotency key) | kept |

  Only the HTTP status and the error code are logged and stored; never the token nor the message of FCM.

### How to turn it on

| Variable | Default | Effect |
|---|---|---|
| `PUSH_PROVIDER` | `fake` | `fake` or `fcm` |
| `FIREBASE_PROJECT_ID` | empty | Firebase project (required with `fcm`) |
| `FIREBASE_CREDENTIALS_PATH` | empty | Path **inside the container** of the service account file (required with `fcm`) |
| `FCM_VALIDATE_ONLY` | `false` | `true`: FCM checks every message and delivers none (dry run) |
| `ALERT_PUSH_MIN_SEVERITY` / `ALERT_PUSH_MAX_DELAY` | `HIGH` / `PT1H` | Which alerts are pushed, and when a pending push expires |
| `ALERT_PUSH_DISPATCH_INTERVAL` / `ALERT_PUSH_DISPATCH_BATCH_SIZE` | `PT0.5S` / `100` | Pace of the push dispatcher |

**The service account file never goes in a repository nor in an image.** In Docker Compose (`rumi-backend/deploy`),
`FIREBASE_CREDENTIALS_PATH` in `deploy/.env` is the path of the file **on the host**; Compose mounts it read only at
`/run/secrets/firebase-service-account.json` and passes that path to the service, with `PUSH_PROVIDER=fcm`. Without
the variable, Compose mounts an empty placeholder and Notification starts with the fake. With `fcm`, the service
**does not start** if the project id is missing or the file does not exist, is empty, cannot be read or is not a
service account; the error names the path and the problem, never the content. On Linux (the EC2 of the demo) the
file must be readable by the `rumi` user of the container, for example `chmod 444`.

### Push in the browser (frontend)

The frontend (another repository) registers each browser with Firebase and sends its token to IAM. Only public
values are involved; none is written here, only where they go:

- `firebaseConfig` of the web app (`apiKey`, `authDomain`, `projectId`, `messagingSenderId`, `appId`, from the
  Firebase console, "Project settings > General > Your apps"): in the Angular `environment.ts`.
- `firebase-messaging-sw.js` (the service worker that shows the notification when the app is closed): in `public/`
  of the frontend, served from the root of the site.
- The **public VAPID key** ("Project settings > Cloud Messaging > Web Push certificates"): in
  `getToken(messaging, { vapidKey })`.
- The token that `getToken` returns: `POST /api/v1/device-tokens` with `{"token", "platform": "WEB"}` (through the
  gateway, signed in). Calling it on every start is fine: a known device publishes nothing new.
- The notification opens `data.link` (or `fcm_options.link` when the site is HTTPS).

### How to test it

- Unit tests (no network, no credentials): `FcmPushGatewayClientTest` (the request against a local stub of FCM,
  each error, `Retry-After`, timeouts), `PushConfigurationTest` (fake by default and with an empty provider; `fcm`
  refuses to start with a missing, empty or invalid file, using service accounts generated with throwaway keys),
  `AlertPushDispatchTest`, `SpanishAlertPushComposerTest`.
- `AlertEmailIntegrationTest` (RabbitMQ, PostgreSQL, GreenMail): a CRITICAL alert pushes once to the device of the
  resident (fake provider) and emails each member; a redelivery sends nothing more.
- With Docker Compose and the fake: `rumi-backend/deploy/scripts/e2e-push-alert.sh`.
- Against the real project, without delivering anything: `FcmValidateOnlyCheck` sends one message with
  `validate_only: true` to a made-up token and prints only the HTTP status and the error code. The credentials work
  when FCM answers about the token (`400 INVALID_ARGUMENT` or `404 UNREGISTERED`), not about the caller (401, 403):

  ```sh
  FCM_CHECK_CREDENTIALS_PATH=<file outside the repo> FCM_CHECK_PROJECT_ID=<project> \
    ./mvnw -q test -Dtest=FcmValidateOnlyCheck -Dsurefire.failIfNoSpecifiedTests=false
  ```

### Limits

- `sent_at` measures until FCM accepts the message; a receipt from the frontend (to measure until the screen) is
  pending.
- A token FCM rejects is deleted here, but IAM keeps it and sends it again in its next `AlertContactChanged`
  (pending: Notification publishes `DeviceTokenRejected` and IAM deletes it). There is no endpoint to delete a
  device at sign-out yet.
- FCM HTTP v1 has no batch endpoint and no idempotency key: one request per device, and an `UNKNOWN` push is not
  retried.
- iOS and Android apps do not exist yet; their blocks in the message are ready for them.

## Integración con AWS End User Messaging SMS

`CRITICAL` alerts also go by **SMS** to every member of the building who gave an alert phone **with its explicit
consent** (IAM, "Alert phone"). Each SMS costs, so there are caps per alert and per hour.

> **Status:** the SMS channel works end to end with the Fake (the default). The `aws` adapter is implemented and
> tested against a local stub of the API, but **it has never sent a real SMS**: the AWS account of the project is on
> the free plan, which has no access to AWS End User Messaging (see "Limitaciones conocidas").

### How it works

- **Who:** the members of the building whose `alert_recipients.phone` is set. IAM puts the phone in
  `AlertContactChanged` only while the user consents; an event without it deletes it here.
- **When:** alerts of `ALERT_SMS_MIN_SEVERITY` (`CRITICAL` by default) or more.
- **One SMS per alert and member:** `AlertDispatchPlanner` stores one `SMS` dispatch per member with a phone, in the
  transaction that raises the alert. `UNIQUE (alert_id, user_id, channel, device_id)` is the idempotency key, and
  `alert_dispatches` never holds the number: the dispatcher reads it from `alert_recipients` when sending.
- **Its own dispatcher** (`SmsDispatchScheduler`, every 1 s, batches of 20), apart from the email and push ones.
- **Expiry:** an SMS still pending 1 h after the alert (`ALERT_SMS_MAX_DELAY`) is `SKIPPED`; the provider gets the
  time left as time to live.
- **Failures:** throttling, 5xx or no connection are retried (3 attempts, 5 s, 10 s... up to 1 min); a rejected
  number, a blocked country, the spend limit or missing permissions are `FAILED`; a timeout after sending is
  `UNKNOWN` and **never retried** (`SendTextMessage` has no idempotency key, a retry could send it twice).
- **The text** fits one GSM-7 segment of 160 characters, with no accents or ñ (a single one turns the SMS into UCS-2,
  70 characters, and doubles the cost). Every variable part comes from a closed set, so the longest text is known:

  ```
  RUMI ALERTA CRITICA 29/11 07:42 (Lima): anomalia detectada por sensor en su edificio. Siga el plan del edificio y a las autoridades. No es alerta oficial.
  ```

  The source is `sensor` (threshold alert) or `sensor y IGP` (seismic risk alert; 160 characters, the longest). No
  name of the building, no link and no identifier. It never orders an evacuation (T4). `GsmAlertSmsComposerTest`
  writes every severity and source at the widest date and checks the length and the characters; the composer and
  `SmsMessage` also refuse at runtime a text that does not fit.

### Adapters (`rumi.sms.provider`, `SMS_PROVIDER`)

| Value | What it does | Class |
|---|---|---|
| `fake` | **Default**, also when empty. Sends nothing; the log says the SMS was "sent" with its key and the masked number (`+51******321`); its message ids start with `fake-sms-` | `FakeSmsSender` |
| `aws` | `SendTextMessage` of AWS End User Messaging SMS (API `pinpoint-sms-voice-v2`, AWS SDK v2). **Not** the SMS API of SNS | `AwsSmsSender` |

`AwsSmsSender` sends each SMS as `TRANSACTIONAL`, with no origination identity (Peru has no sender ID or long codes:
the SMS comes from a shared number), `TimeToLive` until the alert expires (5 s to 72 h) and the optional `MaxPrice`.
SDK retries are off (the dispatcher decides). The `MessageId` of AWS is stored in
`alert_dispatches.provider_message_id`. Errors, by exception and `Reason` (values of the SDK model):

| AWS answer | Outcome |
|---|---|
| `ThrottlingException`, `InternalServerException`, another 5xx, no connection | `TRANSIENT` (retried) |
| `ConflictException` `DESTINATION_PHONE_NUMBER_NOT_VERIFIED` (sandbox) or `DESTINATION_PHONE_NUMBER_OPTED_OUT` | `PERMANENT` |
| `ValidationException` `DESTINATION_COUNTRY_BLOCKED`, `INVALID_PARAMETER`, `PRICE_OVER_THRESHOLD`... | `PERMANENT` |
| `ServiceQuotaExceededException` `MONTHLY_SPEND_LIMIT_REACHED_FOR_TEXT` (the spend limit) | `PERMANENT`, with a WARN |
| `AccessDeniedException` (missing permission, `ACCOUNT_DISABLED`), `ResourceNotFoundException` | `PERMANENT` (a WARN for access) |
| Timeout once the request was sent | `UNKNOWN` (never retried) |

`last_error` and the logs keep only the exception and its `Reason`: the message of AWS may quote the number.

### How to turn it on

| Variable | Default | Effect |
|---|---|---|
| `SMS_PROVIDER` | `fake` | `fake` or `aws` |
| `AWS_REGION` | `us-east-1` | Region of End User Messaging SMS (shared with SES) |
| `SMS_MAX_PRICE` | empty | Maximum price per SMS in USD (for example `0.05000`); empty sends at any price |
| `ALERT_SMS_MIN_SEVERITY` / `ALERT_SMS_MAX_DELAY` | `CRITICAL` / `PT1H` | Which alerts go by SMS, and when a pending SMS expires |
| `ALERT_SMS_MAX_PER_ALERT` / `ALERT_SMS_MAX_PER_HOUR` | `50` / `200` | Caps on cost (see "Costos y topes") |
| `ALERT_SMS_DISPATCH_INTERVAL` / `ALERT_SMS_DISPATCH_BATCH_SIZE` | `PT1S` / `20` | Pace of the SMS dispatcher |

**Credentials** come from the default AWS chain (the role of the instance, `AWS_PROFILE`, or
`AWS_ACCESS_KEY_ID`/`AWS_SECRET_ACCESS_KEY` in the environment); never in the code, in `application.yml` or in
`.env.example`. The minimum IAM permission:

```json
{
  "Version": "2012-10-17",
  "Statement": [{
    "Effect": "Allow",
    "Action": "sms-voice:SendTextMessage",
    "Resource": "*",
    "Condition": {"StringEquals": {"aws:RequestedRegion": "us-east-1"}}
  }]
}
```

`Resource: "*"` because the SMS goes through a shared route with no origination identity of ours; whether the
action can be scoped to an ARN in that case is not verified.

### The sandbox of AWS End User Messaging SMS

A new account starts in the sandbox (AWS documentation, "SMS sandbox"):

- It sends **only to verified destination numbers**, up to **10**; a number can be deleted 24 h after it was added.
- It has a **spend limit of USD 1.00 a month** for SMS. When it is reached, AWS answers
  `MONTHLY_SPEND_LIMIT_REACHED_FOR_TEXT` and Rumi marks those SMS `FAILED` with a WARN; nothing is sent until the
  month ends or the limit is raised. `aws pinpoint-sms-voice-v2 describe-spend-limits` shows it, and
  `set-text-message-spend-limit-override --monthly-limit <n>` lowers it on purpose.

**Verify a destination number** (console: AWS End User Messaging SMS > Destination phone numbers, or the CLI):

```bash
aws pinpoint-sms-voice-v2 create-verified-destination-number --destination-phone-number +51987654321
# -> VerifiedDestinationNumberId
aws pinpoint-sms-voice-v2 send-destination-number-verification-code \
    --verified-destination-number-id <id> --verification-channel TEXT   # only the first code is free
aws pinpoint-sms-voice-v2 verify-destination-number \
    --verified-destination-number-id <id> --verification-code <code>    # status VERIFIED
```

**Leave the sandbox** (production access, to send to numbers that are not verified): an AWS Support case, *Service
limit increase*, service "AWS End User Messaging SMS (Pinpoint)", quota "SMS Production Access", value 1; one case per
region, answered within 24 h. **Raise the spend limit**: Service Quotas > AWS End User Messaging >
`TextMessageMonthlySpend` > *Request increase at account level*.

### Costos y topes

The price per SMS to Peru is in the pricing page of AWS End User Messaging SMS (not copied here: it changes). Cost of
one `CRITICAL` alert = members of the building with an alert phone (up to `max-per-alert`) × price per SMS. Two caps
keep a bug or a burst of alerts from emptying the balance:

| Cap | Default | When it is reached |
|---|---|---|
| `ALERT_SMS_MAX_PER_ALERT` | 50 | The planner gives a `PENDING` SMS to the first 50 members with a phone (by user id, a stable order); the others get a `SKIPPED` dispatch with `SMS_ALERT_CAP`, so the history shows who did not get it |
| `ALERT_SMS_MAX_PER_HOUR` | 200 | Counted when sending: SMS `SENT` or `UNKNOWN` in the last hour, across all alerts. Past it, a due SMS is `SKIPPED` with `SMS_HOURLY_CAP` and a WARN. A PostgreSQL advisory lock (`pg_advisory_xact_lock`) makes the dispatchers of several instances count one after the other |

The email and the push still reach everyone: the caps apply only to SMS. With the sandbox, the USD 1.00 limit of AWS
comes first.

### How to test it

- Unit tests (no network, no credentials): `SmsMessageTest` (number, GSM-7, 160 characters), `GsmAlertSmsComposerTest`
  (every text fits), `AlertSmsPlanningTest` (CRITICAL only, members with a phone, cap per alert),
  `AlertSmsDispatchTest` (sent, expired, no phone, retries, permanent, unknown never retried, cap per hour, the number
  never in the log), `AwsSmsSenderTest` (the real SDK client against a local HTTP stub of the API: the request, every
  exception and `Reason` of the table, the timeout and no connection), `SmsConfigurationTest`.
- `AlertDispatchLockingIntegrationTest` (PostgreSQL): two SMS dispatchers at once keep the cap per hour.
- `AlertContactChangedSubscriberIntegrationTest`: the phone of `AlertContactChanged` is stored and never logged.
- With Docker Compose and the Fake: `rumi-backend/deploy/scripts/e2e-alert-sms.sh`.

### Limitaciones conocidas

- **It needs the paid plan of AWS.** The free plan has no access to AWS End User Messaging (the console sends to
  "Complete your account setup / Free account plan access limitations"), so the `aws` adapter has never been called
  for real: no destination was verified and no `DryRun` was made. The demo uses the Fake.
- **It needs production access** (leaving the sandbox) to send to the numbers of real residents; in the sandbox only
  10 verified numbers get SMS.
- **For Peru the verification code might not arrive**: the AWS guide says the code is sent from an origination
  identity in the country of the destination, and Peru has neither sender IDs nor long codes. Not verified.
- No delivery receipts: `sent_at` is when AWS accepted the SMS (a configuration set with an event destination would
  tell when the phone got it).
- The phone is not verified by IAM with a code (a follow-up, with Cognito).
- **Alternative for production with a RUC:** SMS Fortuna (Peruvian provider). Its site shows an example
  `POST https://api.smscorp.pe/send` with `Authorization: Bearer <API key>` and `{"to":"+51…","message":"…","from":"…"}`
  answering `{"status":"queued","messageId":…}`, but that host did not resolve when checked (29/11/2026), its real
  backend asks for an approved RUC for its "API Notificaciones", and its error codes, idempotency, price and sandbox
  are not documented in public. Only documented here, no adapter: it would be a third value of `rumi.sms.provider`.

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

T10b: apply the `CREATE TABLE` of `outbox_events` (with its indexes) and `latest_reported_earthquake` from
[`docs/schema.sql`](docs/schema.sql). The latest earthquake fills itself when Seismic starts (it announces the latest
stored report) or reports a new one.

The SMS of `CRITICAL` alerts add the phone to the recipients and the `SMS` channel to the dispatches:

```sql
ALTER TABLE alert_recipients ADD COLUMN phone varchar(12) CHECK (phone ~ '^\+519[0-9]{8}$');
ALTER TABLE alert_dispatches DROP CONSTRAINT alert_dispatches_channel_check;
ALTER TABLE alert_dispatches ADD CONSTRAINT alert_dispatches_channel_check
    CHECK (channel IN ('EMAIL', 'PUSH', 'SMS'));
```

Before that, the alert emails (task 2 of EmailSender) and the push (T7) added:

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

Also for T7 (push), on a database created before it:

```sql
CREATE TABLE alert_devices (
    id         uuid          PRIMARY KEY,
    user_id    uuid          NOT NULL,
    token      varchar(1024) NOT NULL UNIQUE,
    platform   varchar(10)   NOT NULL CHECK (platform IN ('ANDROID', 'IOS', 'WEB')),
    updated_at timestamp     NOT NULL
);
CREATE INDEX alert_devices_user_id_idx ON alert_devices (user_id);
ALTER TABLE alert_dispatches ADD COLUMN device_id uuid;
ALTER TABLE alert_dispatches DROP CONSTRAINT alert_dispatches_channel_check;
ALTER TABLE alert_dispatches ADD CONSTRAINT alert_dispatches_channel_check CHECK (channel IN ('EMAIL', 'PUSH'));
ALTER TABLE alert_dispatches ADD CHECK ((channel = 'PUSH') = (device_id IS NOT NULL));
ALTER TABLE alert_dispatches DROP CONSTRAINT alert_dispatches_alert_id_user_id_channel_key;
ALTER TABLE alert_dispatches ADD UNIQUE NULLS NOT DISTINCT (alert_id, user_id, channel, device_id);
DROP INDEX alert_dispatches_pending_idx;
CREATE INDEX alert_dispatches_pending_idx ON alert_dispatches (channel, next_attempt_at) WHERE status = 'PENDING';
```

The devices registered before T7 reach Notification with the IAM backfill (its README, same section).

Existing users get their contact from IAM with the backfill of the IAM README ("Databases created before this
change").

## Events for the platform (T10b)

Notification publishes its own events through a **transactional outbox** (same pattern as `rumi-iam-service`): each
event is written in `outbox_events` in the transaction that changes the alert, and a relay publishes it with
publisher confirms, backoff and up to 10 attempts. Only ids and times in the payloads, never the text of the alert.

| Event | Exchange / routing key | When | Consumer |
|---|---|---|---|
| `AlertAcknowledged` | `rumi.notification.events` / `notification.alert.acknowledged` | An administrator acknowledges an alert | IAM (audit timeline of that user) |
| `AlertResolved` | `rumi.notification.events` / `notification.alert.resolved` | An administrator resolves an alert | IAM (audit timeline of that user) |
| `PlatformSmsSent` | `rumi.notification.events` / `notification.platform.sms-sent` | A PLATFORM_ADMIN sends a platform SMS (T10e) | IAM (audit log of the platform, `PLATFORM_SMS_SENT`, with the reason) |
| `SeismicEventReported` (consumed) | `rumi.seismic-correlation.events` / `seismic-correlation.event.reported`, queue `rumi.notification.seismic-event-reported` (+ `.dlq`) | Seismic stores or revises an IGP report | Notification keeps `latest_reported_earthquake` |

```json
{"eventId": "4e5f...", "alertId": "0b7e...", "buildingId": "7a9b...", "userId": "c1d2...",
 "occurredAt": "2026-11-29T10:00:00Z"}
```

**Latest earthquake.** `latest_reported_earthquake` has one row: the latest earthquake reported by the IGP (code,
magnitude, reference, epicenter, depth, time), from which the platform SMS template `LATEST_EARTHQUAKE` is composed in
T10e without calling Seismic or the IGP. A report replaces it only if the earthquake is later, or it is a newer
revision of the same code with other values; an announcement repeated (Seismic announces the latest again when it
starts) or arriving late changes nothing, so no `processed_events` are needed. A single consumer applies them in order
and the row is locked while it is updated. A malformed or incomplete message goes to the dead letter queue after the
listener gives up (3 attempts for any other failure).

## SMS de la plataforma (T10e)

A `PLATFORM_ADMIN` sends SMS to the members of the buildings only with **closed templates**: the service writes the
text, never the staff. Free text would need a new consent of the recipients and stays out (pending).

| Template | Text (one GSM-7 segment, no accents) | Params |
|---|---|---|
| `LATEST_EARTHQUAKE` | The latest earthquake reported by the IGP (`latest_reported_earthquake`): magnitude, date and time in Lima and the reference, and "Informativo, no es alerta oficial." (Rumi complements the SASPe). `409` if the IGP has not reported one | none |
| `DRILL_SCHEDULED` | A drill on a date and time in Lima, with a reminder to read the evacuation plan of the building | `scheduledAt` (ISO 8601 with offset, in the next 90 days) |
| `CHANNEL_TEST` | A test of the SMS channel | none |

1. `POST .../sms/preview` with `{template, params?}` returns `{previewId, text, length, recipients, estimatedCostUsd,
   expiresAt}`. The preview lasts `PLATFORM_SMS_PREVIEW_TTL` (10 minutes).
2. `POST .../sms` with `{previewId, reason, confirm: true}` returns `202 {campaignId, recipients}`. Only the admin who
   asked for the preview sends it, once and before it expires (`409` otherwise).

| Rule | Detail |
|---|---|
| Recipients | Members with an alert phone and consent (`alert_recipients.phone`, from IAM), read again when sending; one SMS per user even if it belongs to several buildings |
| Caps | `PLATFORM_SMS_MAX_PER_SEND` (200) recipients per send (`409`) and `PLATFORM_SMS_MAX_PER_HOUR` (300) platform SMS per hour across sends (`429`); counted from `platform_sms_campaigns` |
| Audit | `PlatformSmsSent` by the outbox, in the same transaction: actor, role, reason, template and number of recipients, never phones or text. IAM records `PLATFORM_SMS_SENT` |
| Provider | The same `SmsSender` as the alert SMS (`fake` by default; `aws` needs the paid plan). One attempt per SMS after the commit, no retries (no idempotency key at the provider); each outcome is logged with the masked number |
| Who | The gateway keeps the routes for `PLATFORM_ADMIN` and this service checks it again: no identity `401`, any other role `403` |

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
| `MESSAGING_ENABLED`, `OUTBOX_RELAY_ENABLED`, `OUTBOX_RELAY_INTERVAL`, `OUTBOX_RETENTION` | `true`, `true`, `PT2S`, `P7D` (T10b) |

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
│                                the planner and the dispatchers of the alert emails, pushes and SMS (AlertSmsDispatchService),
│                                AlertChannelPolicy, SmsCaps
├── domain
│   ├── model                    Alert, SensorThreshold, AlertRecipient, AlertDispatch and their enums
│   ├── repository               repository ports
│   └── service                  EmailSender, PushGatewayClient and SmsSender ports, their messages and exceptions,
│                                AlertEmailComposer, AlertPushComposer, AlertSmsComposer
└── infrastructure
    ├── config                   Clock
    ├── dispatch                 alert dispatch configuration (rumi.alerts.*), email, push and SMS schedulers
    ├── email                    fake, SMTP and SES adapters, email templates and composer
    ├── push                     fake and FCM HTTP v1 adapters, service account access tokens, push composer
    ├── sms                      fake and AWS End User Messaging SMS adapters, GSM-7 SMS composer
    ├── messaging                RabbitMQ: risk event listener, AlertContactChanged listener, queues
    ├── persistence              JPA entities and repository adapters
    ├── seed                     sample data of the dev profile
    └── web                      controllers, DTOs, error handling and OpenAPI examples
```
