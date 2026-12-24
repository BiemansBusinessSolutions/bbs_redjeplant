-- 0002_stripe: the checkout page a garden opened last, so that pressing "pay" twice never makes two subscriptions.
-- Never edit after merge; add a new file. Everything else about a payment stays at Stripe.

CREATE TABLE stripe_checkout (
    -- garden.billing_ref; it can move to another garden, so this is not a reference to one.
    billing_ref BINARY(16) NOT NULL PRIMARY KEY,
    session_id  VARCHAR(191) NOT NULL,
    created_at  DATETIME NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=ascii;
