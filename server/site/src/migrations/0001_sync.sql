-- 0001_sync: gardens (one set of plants that syncs between devices), their encrypted records and photos, and
-- what is paid for them. Never edit after merge; add a new file. Spec: shared/sync/SPEC.md.

CREATE TABLE garden (
    -- Derived from the plant code on the device.
    id           BINARY(16) NOT NULL PRIMARY KEY,
    -- SHA-256 of the secret that proves a device has the code.
    auth_hash    BINARY(32) NOT NULL,
    -- The only name payment providers get for this garden.
    billing_ref  BINARY(16) NOT NULL,
    -- Another value means another garden under the same code: devices then start over.
    epoch        BINARY(16) NOT NULL,
    -- Goes up by one with every accepted record.
    seq          BIGINT UNSIGNED NOT NULL DEFAULT 0,
    record_count INT UNSIGNED NOT NULL DEFAULT 0,
    photo_bytes  BIGINT UNSIGNED NOT NULL DEFAULT 0,
    created_at   DATETIME NOT NULL,
    UNIQUE KEY garden_billing_ref (billing_ref)
) ENGINE=InnoDB DEFAULT CHARSET=ascii;

CREATE TABLE sync_record (
    garden_id BINARY(16) NOT NULL,
    id        BINARY(16) NOT NULL,
    seq       BIGINT UNSIGNED NOT NULL,
    version   INT UNSIGNED NOT NULL,
    data      MEDIUMBLOB NOT NULL,
    PRIMARY KEY (garden_id, id),
    UNIQUE KEY sync_record_seq (garden_id, seq),
    CONSTRAINT sync_record_garden FOREIGN KEY (garden_id) REFERENCES garden (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=ascii;

-- The encrypted pictures themselves are files (src/Photos.php).
CREATE TABLE sync_photo (
    garden_id BINARY(16) NOT NULL,
    id        BINARY(16) NOT NULL,
    size      INT UNSIGNED NOT NULL,
    PRIMARY KEY (garden_id, id),
    CONSTRAINT sync_photo_garden FOREIGN KEY (garden_id) REFERENCES garden (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=ascii;

-- One row per subscription at a provider; a garden can have an old one and a new one.
CREATE TABLE subscription (
    provider     VARCHAR(10) NOT NULL,
    external_id  VARCHAR(191) NOT NULL,
    garden_id    BINARY(16) NOT NULL,
    -- Sync works until this moment (UTC), days of grace included.
    access_until DATETIME NOT NULL,
    -- Whether it is paid again after that.
    renews       TINYINT(1) NOT NULL,
    updated_at   DATETIME NOT NULL,
    PRIMARY KEY (provider, external_id),
    KEY subscription_garden (garden_id),
    CONSTRAINT subscription_garden FOREIGN KEY (garden_id) REFERENCES garden (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=ascii;

-- How often something happened from one address in one day (src/RateLimit.php).
CREATE TABLE rate_limit (
    bucket BINARY(32) NOT NULL PRIMARY KEY,
    day    DATE NOT NULL,
    hits   INT UNSIGNED NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=ascii;
