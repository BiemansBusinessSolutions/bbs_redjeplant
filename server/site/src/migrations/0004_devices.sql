-- 0004_devices: which devices sync with a garden, so that one can be removed, and the sealed plant codes that wait for a new
-- device. Never edit after merge; add a new file. Spec: shared/sync/SPEC.md, Devices and Connecting with a QR code.

CREATE TABLE sync_device (
    garden_id BINARY(16) NOT NULL,
    -- Random, made by the device for this garden.
    id        BINARY(16) NOT NULL,
    -- Its name and the day it last synced, encrypted by the device. NULL when it was removed.
    data      VARBINARY(1024) NULL,
    removed   TINYINT(1) NOT NULL DEFAULT 0,
    -- The order in which they came.
    n         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    PRIMARY KEY (garden_id, id),
    UNIQUE KEY sync_device_n (n),
    CONSTRAINT sync_device_garden FOREIGN KEY (garden_id) REFERENCES garden (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=ascii;

CREATE TABLE sync_pair (
    -- A hash of the public key in the QR code.
    id         BINARY(16) NOT NULL PRIMARY KEY,
    garden_id  BINARY(16) NOT NULL,
    -- The plant code, sealed for that key.
    data       VARBINARY(256) NOT NULL,
    expires_at DATETIME NOT NULL,
    UNIQUE KEY sync_pair_garden (garden_id),
    CONSTRAINT sync_pair_garden FOREIGN KEY (garden_id) REFERENCES garden (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=ascii;
