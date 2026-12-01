-- Used by ShedLock so alert cooldowns are shared across worker pods. In deployed environments this table is created
-- by the subject access request API, which owns the shared database schema.
CREATE TABLE shedlock
(
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP(3) NULL,
    locked_at  TIMESTAMP(3) NULL,
    locked_by  VARCHAR(255) NULL
);
