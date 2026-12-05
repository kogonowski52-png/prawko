CREATE TABLE admins (
    id INTEGER PRIMARY KEY,
    username TEXT NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    active INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0, 1))
);
CREATE TABLE accounts (
    id TEXT PRIMARY KEY,
    created_at INTEGER NOT NULL,
    recovery_hash TEXT UNIQUE
);
CREATE TABLE devices (
    credential_hash TEXT PRIMARY KEY,
    installation_hash TEXT NOT NULL UNIQUE,
    account_id TEXT NOT NULL REFERENCES accounts(id),
    created_at INTEGER NOT NULL
);
CREATE INDEX devices_account ON devices(account_id);
CREATE TABLE campaigns (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL COLLATE NOCASE UNIQUE,
    created_at INTEGER NOT NULL,
    archived_at INTEGER
);
CREATE TABLE codes (
    id TEXT PRIMARY KEY,
    digest TEXT NOT NULL UNIQUE,
    masked TEXT NOT NULL,
    campaign_id INTEGER NOT NULL REFERENCES campaigns(id),
    days INTEGER CHECK (days > 0),
    activation_limit INTEGER CHECK (activation_limit > 0),
    activation_count INTEGER NOT NULL DEFAULT 0 CHECK (activation_count >= 0),
    starts_at INTEGER,
    ends_at INTEGER,
    active INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0, 1)),
    note TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    CHECK (starts_at IS NULL OR ends_at IS NULL OR starts_at < ends_at)
);
CREATE INDEX codes_campaign ON codes(campaign_id);
CREATE INDEX codes_created ON codes(created_at);
CREATE TABLE grants (
    id TEXT PRIMARY KEY,
    account_id TEXT NOT NULL REFERENCES accounts(id),
    code_id TEXT REFERENCES codes(id),
    admin_id INTEGER REFERENCES admins(id),
    activated_at INTEGER NOT NULL,
    starts_at INTEGER NOT NULL,
    ends_at INTEGER,
    days INTEGER CHECK (days > 0),
    revoked_at INTEGER,
    revoked_by INTEGER REFERENCES admins(id),
    note TEXT NOT NULL DEFAULT '',
    CHECK ((code_id IS NULL) != (admin_id IS NULL)),
    CHECK ((ends_at IS NULL) = (days IS NULL)),
    CHECK (ends_at IS NULL OR starts_at < ends_at)
);
CREATE INDEX grants_account_schedule ON grants(account_id, revoked_at, starts_at, ends_at);
CREATE INDEX grants_expiry ON grants(revoked_at, ends_at);
CREATE TABLE redemptions (
    code_id TEXT NOT NULL REFERENCES codes(id),
    account_id TEXT NOT NULL REFERENCES accounts(id),
    grant_id TEXT NOT NULL UNIQUE REFERENCES grants(id),
    request_id TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    PRIMARY KEY (code_id, account_id),
    UNIQUE (account_id, request_id)
);
CREATE INDEX redemptions_created ON redemptions(created_at);
CREATE TABLE conversions (
    account_id TEXT PRIMARY KEY REFERENCES accounts(id),
    code_id TEXT NOT NULL REFERENCES codes(id),
    purchase_hash TEXT NOT NULL UNIQUE,
    paid_at INTEGER NOT NULL,
    created_at INTEGER NOT NULL
);
CREATE INDEX conversions_code ON conversions(code_id);
CREATE TABLE operator_log (
    id INTEGER PRIMARY KEY,
    admin_id INTEGER NOT NULL REFERENCES admins(id),
    action TEXT NOT NULL,
    target TEXT NOT NULL,
    detail TEXT NOT NULL,
    created_at INTEGER NOT NULL
);
CREATE TABLE rate_limits (
    bucket TEXT PRIMARY KEY,
    count INTEGER NOT NULL,
    expires_at INTEGER NOT NULL
);
CREATE INDEX rate_expiry ON rate_limits(expires_at);
CREATE TABLE recovery_changes (
    account_id TEXT NOT NULL REFERENCES accounts(id),
    request_id TEXT NOT NULL,
    digest TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    PRIMARY KEY (account_id, request_id)
);
CREATE INDEX recovery_changes_created ON recovery_changes(created_at);
PRAGMA user_version = 1;
