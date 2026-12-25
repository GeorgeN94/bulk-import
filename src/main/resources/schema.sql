-- The UNIQUE constraints are what prevents duplicates. Application code relies on them
-- and never decides by itself whether a record is new.

CREATE TABLE IF NOT EXISTS client (
    id         TEXT PRIMARY KEY NOT NULL,
    clinic_id  TEXT NOT NULL,
    source_id  TEXT NOT NULL,
    first_name TEXT NOT NULL,
    last_name  TEXT NOT NULL,
    email      TEXT,
    UNIQUE (clinic_id, source_id)
);

CREATE TABLE IF NOT EXISTS patient (
    id            TEXT PRIMARY KEY NOT NULL,
    clinic_id     TEXT NOT NULL,
    source_id     TEXT NOT NULL,
    name          TEXT NOT NULL,
    species       TEXT NOT NULL,
    date_of_birth TEXT,
    owner_id      TEXT NOT NULL REFERENCES client (id),
    UNIQUE (clinic_id, source_id)
);
