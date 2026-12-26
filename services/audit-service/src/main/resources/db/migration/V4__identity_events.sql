-- Keycloak's login and administration events in the audit chain (ADR-0035).

-- How far each of Keycloak's two lists has been read. Saved in the transaction that records what was read. The events
-- themselves are recognised by processed_events, so a lost or older position only means reading them once more.
CREATE TABLE identity_event_position (
    source        TEXT PRIMARY KEY CHECK (source IN ('USERS', 'ADMINISTRATION')),
    last_event_id UUID,
    last_event_at TIMESTAMPTZ,
    complete_at   TIMESTAMPTZ,
    recording_off BOOLEAN NOT NULL,
    CHECK ((last_event_id IS NULL) = (last_event_at IS NULL))
);

-- ShedLock (ADR-0008): one row per scheduled job; the instance that holds a row until lock_until runs the job, so the
-- events are collected once per cluster. The times come from the database clock (usingDbTime), so instances with skewed
-- clocks still agree.
CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP    NOT NULL,
    locked_at  TIMESTAMP    NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);
