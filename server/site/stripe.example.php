<?php
// Example of ~/sites/redjeplant.nl/.deploy/stripe.php on the server. Real keys never go in this repo.
// src/stripe-setup.php writes the real one: see server/STRIPE.md.
return [
    // A restricted key (rk_live_…) of the Stripe account of Red je plant.
    'secret_key' => 'rk_test_example',
    // Of the webhook endpoint https://redjeplant.nl/v1/billing/stripe/webhook.
    'webhook_secret' => 'whsec_example',
    // The monthly price, and the VAT that is included in it.
    'price' => 'price_example',
    'tax_rate' => 'txr_example',
    // The customer portal: payment method, invoices, stopping.
    'portal' => 'bpc_example',
    // Its public address, for who lost the plant code.
    'portal_login' => 'https://billing.stripe.com/p/login/example',
];
