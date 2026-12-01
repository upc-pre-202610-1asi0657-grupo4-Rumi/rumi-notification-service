-- Schema of notificationsdb (PostgreSQL), the database of rumi-notification-service.
-- The default profile runs Hibernate with ddl-auto=validate, so these tables must exist.
-- Create the database first:  CREATE DATABASE notificationsdb;
-- Buildings, sensors, risk indexes and seismic events belong to other services: they are
-- referenced by identifier only, without foreign keys (one database per service).

CREATE TABLE alerts (
    id                  uuid             PRIMARY KEY,
    building_id         uuid             NOT NULL,
    type                varchar(30)      NOT NULL CHECK (type IN ('SEISMIC_RISK', 'THRESHOLD_EXCEEDED')),
    severity            varchar(20)      NOT NULL CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    status              varchar(20)      NOT NULL CHECK (status IN ('OPEN', 'ACKNOWLEDGED', 'RESOLVED')),
    title               varchar(120)     NOT NULL,
    message             varchar(500)     NOT NULL,
    evacuation_required boolean          NOT NULL,
    risk_index_id       uuid             UNIQUE,
    seismic_event_id    uuid,
    sensor_id           uuid,
    zone                varchar(50),
    measured_value      double precision,
    occurred_at         timestamp        NOT NULL,
    created_at          timestamp        NOT NULL,
    acknowledged_at     timestamp,
    acknowledged_by     uuid,
    resolved_at         timestamp
);

CREATE TABLE sensor_thresholds (
    sensor_id      uuid             PRIMARY KEY,
    building_id    uuid             NOT NULL,
    warning_value  double precision NOT NULL CHECK (warning_value > 0),
    critical_value double precision NOT NULL,
    updated_at     timestamp        NOT NULL,
    CHECK (warning_value < critical_value)
);

-- Who gets the alerts of each building (residents and administrator), from the AlertContactChanged events of
-- rumi-iam-service. Only the user, the building, the email and the alert phone (Ley 29733): they are used only to
-- send alerts, they never reach the logs whole, and the rows go away when IAM reports that the user left the
-- building. phone (SMS of CRITICAL alerts) is set only while the user consents; null otherwise.
CREATE TABLE alert_recipients (
    user_id     uuid         NOT NULL,
    building_id uuid         NOT NULL,
    email       varchar(254) NOT NULL,
    phone       varchar(12)  CHECK (phone ~ '^\+519[0-9]{8}$'),
    PRIMARY KEY (user_id, building_id)
);

-- The last AlertContactChanged applied per user, so that a redelivered or older event is discarded even after
-- every row of the user was deleted. No personal data beyond the user id.
CREATE TABLE alert_contact_versions (
    user_id          uuid      PRIMARY KEY,
    last_event_id    uuid      NOT NULL,
    last_occurred_at timestamp NOT NULL
);

-- One delivery of an alert to one member of the building through one channel: EMAIL (one per member) or PUSH (one
-- per device of the member, device_id). UNIQUE (alert_id, user_id, channel, device_id) is the idempotency key: an
-- alert never reaches a user twice per channel and device. No address, token or body: the dispatcher reads them from
-- alert_recipients and alert_devices when it sends.
-- QA-01 (delivery time) = sent_at - alerts.created_at.
CREATE TABLE alert_dispatches (
    id                  uuid         PRIMARY KEY,
    alert_id            uuid         NOT NULL REFERENCES alerts (id),
    building_id         uuid         NOT NULL,
    user_id             uuid         NOT NULL,
    channel             varchar(10)  NOT NULL CHECK (channel IN ('EMAIL', 'PUSH', 'SMS')),
    device_id           uuid,
    status              varchar(10)  NOT NULL CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'UNKNOWN', 'SKIPPED')),
    attempts            integer      NOT NULL,
    next_attempt_at     timestamp    NOT NULL,
    provider_message_id varchar(200),
    last_error          varchar(200),
    created_at          timestamp    NOT NULL,
    sent_at             timestamp,
    CHECK ((channel = 'PUSH') = (device_id IS NOT NULL)),
    UNIQUE NULLS NOT DISTINCT (alert_id, user_id, channel, device_id)
);

-- Devices that get the push alerts of their user (T7), from the same AlertContactChanged events. The Firebase token
-- is used only to push alerts and never reaches the logs. updated_at is when IAM last registered the device: it
-- decides who owns a token that moved between users. A device rejected by FCM (unregistered) is deleted.
CREATE TABLE alert_devices (
    id         uuid          PRIMARY KEY,
    user_id    uuid          NOT NULL,
    token      varchar(1024) NOT NULL UNIQUE,
    platform   varchar(10)   NOT NULL CHECK (platform IN ('ANDROID', 'IOS', 'WEB')),
    updated_at timestamp     NOT NULL
);

CREATE INDEX alert_recipients_building_id_idx ON alert_recipients (building_id);
CREATE INDEX alert_devices_user_id_idx ON alert_devices (user_id);
CREATE INDEX alert_dispatches_pending_idx ON alert_dispatches (channel, next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX alerts_building_id_created_at_idx ON alerts (building_id, created_at DESC);
CREATE INDEX alerts_sensor_id_idx ON alerts (sensor_id);
CREATE INDEX sensor_thresholds_building_id_idx ON sensor_thresholds (building_id);

-- Transactional outbox (T10b, same pattern as rumi-iam-service). AlertAcknowledged and AlertResolved are written in
-- the same transaction as the change of the alert and published later by the relay to rumi.notification.events.
-- Only ids and times in the payloads. Published and failed rows are deleted after 7 days.
CREATE TABLE outbox_events (
    id              uuid          PRIMARY KEY,
    event_id        uuid          NOT NULL UNIQUE,
    aggregate_id    uuid          NOT NULL,
    event_type      varchar(100)  NOT NULL,
    payload         jsonb         NOT NULL,
    occurred_at     timestamp     NOT NULL,
    published_at    timestamp,
    attempts        integer       NOT NULL DEFAULT 0,
    last_error      varchar(1000),
    next_attempt_at timestamp     NOT NULL,
    failed_at       timestamp
);
CREATE INDEX outbox_events_pending_idx ON outbox_events (next_attempt_at)
    WHERE published_at IS NULL AND failed_at IS NULL;
CREATE INDEX outbox_events_published_at_idx ON outbox_events (published_at)
    WHERE published_at IS NOT NULL;
CREATE INDEX outbox_events_failed_at_idx ON outbox_events (failed_at)
    WHERE failed_at IS NOT NULL;

-- The latest earthquake reported by the IGP (T10b), from SeismicEventReported of Seismic, for the platform SMS template
-- LATEST_EARTHQUAKE (T10e). One row at most (id = 1). reported_at is when Seismic stored or revised the report.
CREATE TABLE latest_reported_earthquake (
    id          smallint     PRIMARY KEY CHECK (id = 1),
    igp_code    varchar(20)  NOT NULL,
    magnitude   double precision NOT NULL,
    reference   varchar(300) NOT NULL,
    latitude    double precision NOT NULL,
    longitude   double precision NOT NULL,
    depth_km    double precision,
    occurred_at timestamp    NOT NULL,
    reported_at timestamp    NOT NULL
);

-- Platform SMS with closed templates (T10e): the preview a PLATFORM_ADMIN asks for and, once confirmed with a reason,
-- its send. The text is canonical (written by the service, one GSM-7 segment). No phone is stored: the numbers are
-- read from alert_recipients when sending. sent_recipients feeds the cap of platform SMS per hour.
CREATE TABLE platform_sms_campaigns (
    id                 uuid          PRIMARY KEY,
    template           varchar(30)   NOT NULL CHECK (template IN ('LATEST_EARTHQUAKE', 'DRILL_SCHEDULED', 'CHANNEL_TEST')),
    text               varchar(160)  NOT NULL,
    created_by         uuid          NOT NULL,
    created_at         timestamp     NOT NULL,
    expires_at         timestamp     NOT NULL,
    preview_recipients integer       NOT NULL CHECK (preview_recipients >= 0),
    estimated_cost_usd numeric(10,2) NOT NULL,
    status             varchar(10)   NOT NULL CHECK (status IN ('PREVIEWED', 'SENT')),
    reason             varchar(500),
    sent_at            timestamp,
    sent_recipients    integer       NOT NULL DEFAULT 0,
    CHECK ((status = 'SENT') = (sent_at IS NOT NULL AND reason IS NOT NULL))
);
CREATE INDEX platform_sms_campaigns_sent_at_idx ON platform_sms_campaigns (sent_at) WHERE status = 'SENT';
