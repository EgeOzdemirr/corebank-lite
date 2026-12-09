-- ShedLock (ADR-0008): one row per scheduled job; the instance that holds a row until lock_until runs the job, so the
-- consent expiry job runs once per cluster. The times come from the database clock (usingDbTime), so instances with
-- skewed clocks still agree.
CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP    NOT NULL,
    locked_at  TIMESTAMP    NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);
