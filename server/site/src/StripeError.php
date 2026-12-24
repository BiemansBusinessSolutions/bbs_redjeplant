<?php
// A failed call to Stripe. Its message, which may be logged, has Stripe's error code only; never the request, the key
// or the response. $detail is Stripe's own explanation: for the person who runs stripe-setup.php, never for a log.
declare(strict_types=1);

final class StripeError extends RuntimeException
{
    public function __construct(public readonly int $status, public readonly string $stripeCode = '', public readonly string $detail = '')
    {
        parent::__construct("Stripe answered $status" . ($stripeCode === '' ? '' : " ($stripeCode)"));
    }
}
