-- ShedLock (ADR-0008): one row per scheduled job; the instance that holds a row until lock_until runs the job. The
-- times come from the database clock (usingDbTime), so instances with skewed clocks still agree.
CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP    NOT NULL,
    locked_at  TIMESTAMP    NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);

-- The correlation id of the request that created the transfer. Events that the system publishes later for the same
-- transfer (approval expiry, posting recovery) carry it too, so one transfer's events stay linked (ADR-0008). Rows
-- from before this migration have none; their system events get a new id.
ALTER TABLE transfer ADD COLUMN correlation_id VARCHAR(64);
