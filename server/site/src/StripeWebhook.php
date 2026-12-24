<?php
// Checks that a webhook call comes from Stripe, and finds the subscription it is about.
// https://docs.stripe.com/webhooks#verify-manually
declare(strict_types=1);

final class StripeWebhook
{
    private const TOLERANCE_SECONDS = 300;

    /** The event, or null when the signature is missing, wrong or too old. */
    public static function verify(string $payload, string $header, #[SensitiveParameter] string $secret, int $now): ?array
    {
        $time = null;
        $signatures = [];
        foreach (explode(',', $header) as $part) {
            [$key, $value] = array_pad(explode('=', trim($part), 2), 2, '');
            if ($key === 't' && ctype_digit($value)) {
                $time = (int) $value;
            } elseif ($key === 'v1') {
                $signatures[] = $value;
            }
        }
        if ($secret === '' || $time === null || abs($now - $time) > self::TOLERANCE_SECONDS) {
            return null;
        }
        $expected = hash_hmac('sha256', "$time.$payload", $secret);
        $valid = false;
        foreach ($signatures as $signature) {
            $valid = hash_equals($expected, $signature) || $valid;
        }
        if (!$valid) {
            return null;
        }
        $event = json_decode($payload, true);
        return is_array($event) ? $event : null;
    }

    /** Only the id: what the subscription looks like now is asked from Stripe, never read from the event. */
    public static function subscriptionId(array $event): ?string
    {
        $object = $event['data']['object'] ?? null;
        if (!is_array($object)) {
            return null;
        }
        $id = match ($object['object'] ?? null) {
            'subscription' => $object['id'] ?? null,
            'checkout.session' => $object['subscription'] ?? null,
            'invoice' => $object['parent']['subscription_details']['subscription'] ?? null,
            default => null,
        };
        return is_string($id) && preg_match('/^sub_[A-Za-z0-9_]+$/', $id) === 1 ? $id : null;
    }
}
