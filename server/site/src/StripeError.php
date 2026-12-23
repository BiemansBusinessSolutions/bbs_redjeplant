<?php
// A failed call to Stripe. Carries Stripe's error code only; never the request, the key or the response.
declare(strict_types=1);

final class StripeError extends RuntimeException
{
    public function __construct(public readonly int $status, public readonly string $stripeCode = '')
    {
        parent::__construct("Stripe answered $status" . ($stripeCode === '' ? '' : " ($stripeCode)"));
    }
}
