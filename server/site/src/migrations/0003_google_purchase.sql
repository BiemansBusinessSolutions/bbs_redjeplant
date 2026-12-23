-- 0003_google_purchase: the purchase token of each Google Play subscription, to ask Google about it again. Never edit
-- after merge; add a new file. subscription.external_id is the SHA-256 of the token, because a token can be longer than that column.

CREATE TABLE google_purchase (
    external_id    VARCHAR(191) NOT NULL PRIMARY KEY,
    provider       VARCHAR(10) NOT NULL DEFAULT 'google',
    purchase_token VARCHAR(1000) NOT NULL,
    -- When Google was asked last, whether it answered or not.
    checked_at     DATETIME NOT NULL,
    CONSTRAINT google_purchase_subscription FOREIGN KEY (provider, external_id) REFERENCES subscription (provider, external_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=ascii;
