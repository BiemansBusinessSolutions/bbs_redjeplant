<?php
// Paying for sync with Stripe, on the website: https://redjeplant.nl/v1/billing/stripe/… (server/STRIPE.md).
//
// Stripe knows a garden only by its billing_ref, and we keep nothing about the payer: no name, no e-mail address,
// no customer id. What a subscription is worth is always asked from Stripe, never read from a notification, so
// notifications may come late, twice or in the wrong order.
declare(strict_types=1);

final class StripeBilling
{
    private const SITE = 'https://redjeplant.nl';
    private const PREFIX = '/v1/billing/stripe/';
    private const LANGUAGES = ['nl', 'en', 'fr', 'de'];
    /** Renewing takes Stripe about an hour, and its message can be late. */
    private const SLACK = '+1 day';
    /** A renewal that failed: sync goes on while Stripe tries again. */
    private const GRACE = '+14 days';
    /** The legal time to change your mind is 14 days, counted from the day after. */
    private const WITHDRAW = '+15 days';

    /** @param array<string, mixed> $config the contents of .deploy/stripe.php */
    public function __construct(
        private readonly PDO $db,
        private readonly StripeClient $stripe,
        private readonly array $config,
        private readonly int $now,
    ) {
    }

    /** @return array<string, mixed> */
    public static function handle(PDO $db, string $method, string $path): array
    {
        $config = Config::load('stripe');
        $billing = new self($db, new StripeClient((string) $config['secret_key']), $config, time());
        $action = str_starts_with($path, self::PREFIX) ? substr($path, strlen(self::PREFIX)) : '';
        try {
            if ($method === 'GET' && $action === 'price') {
                return $billing->price();
            }
            if ($method !== 'POST') {
                throw new ApiError(404, 'not_found');
            }
            if ($action === 'webhook') {
                return $billing->webhook(Api::body(1 << 20), (string) ($_SERVER['HTTP_STRIPE_SIGNATURE'] ?? ''));
            }
            $garden = Garden::authenticate($db);
            return match ($action) {
                'checkout' => $billing->checkout($garden, Api::json(1000)['language'] ?? null),
                'refresh' => $billing->refresh($garden),
                'portal' => $billing->portal($garden, Api::json(1000)['language'] ?? null),
                'withdraw' => $billing->withdraw($garden),
                default => throw new ApiError(404, 'not_found'),
            };
        } catch (StripeError $e) {
            error_log('stripe: ' . $e->getMessage() . " during $action");
            throw new ApiError(502, 'payment_provider');
        }
    }

    /** What it costs, so that a new price does not need a new version of the site. Asked at most once an hour. */
    public function price(): array
    {
        // Not in the database: losing it costs one request.
        $file = sys_get_temp_dir() . '/rjp-price-' . hash('sha256', json_encode($this->config)) . '.json';
        $cached = @filemtime($file) > $this->now - 3600 ? json_decode((string) @file_get_contents($file), true) : null;
        if (is_array($cached)) {
            return $cached;
        }
        $price = $this->stripe->get('prices/' . $this->config['price']);
        $answer = [
            'amount' => (int) $price['unit_amount'],
            'currency' => (string) $price['currency'],
            'interval' => (string) $price['recurring']['interval'],
            // For who pays but lost the plant code: Stripe signs them in with the e-mail address they paid with.
            'manage_url' => (string) ($this->config['portal_login'] ?? ''),
        ];
        @file_put_contents($file, json_encode($answer), LOCK_EX);
        return $answer;
    }

    /** The payment page of Stripe for this garden. */
    public function checkout(array $garden, mixed $language): array
    {
        $ref = $garden['billing_ref'];
        return $this->exclusive("ref|$ref", function () use ($garden, $ref, $language): array {
            $last = $this->lastSession($ref);
            if ($last !== null && $last['status'] === 'open') {
                return ['url' => $last['url']];
            }
            if (is_string($last['subscription'] ?? null)) {
                $this->update($last['subscription']);
            }
            // Nobody pays twice, also not beside an app store. A subscription that will be paid again counts even
            // while a payment is late: that is repaired on the portal.
            $state = Subscriptions::forGarden($this->db, $garden['id']);
            if ($state['renews'] || ($state['state'] === 'active' && $state['provider'] !== 'gift')) {
                throw new ApiError(409, 'has_subscription');
            }
            $session = $this->stripe->post('checkout/sessions', [
                'mode' => 'subscription',
                'line_items' => [['price' => $this->config['price'], 'quantity' => 1]],
                'client_reference_id' => $ref,
                'subscription_data' => ['metadata' => ['billing_ref' => $ref], 'default_tax_rates' => [$this->config['tax_rate']]],
                'success_url' => self::SITE . '/sync?paid=1',
                'cancel_url' => self::SITE . '/sync',
                'locale' => self::language($language),
                // The page stays usable for a day.
                'expires_at' => $this->now + 86400 - 60,
            ]);
            $this->db->exec('DELETE FROM stripe_checkout WHERE created_at < UTC_TIMESTAMP() - INTERVAL 30 DAY');
            $this->db->prepare('REPLACE INTO stripe_checkout (billing_ref, session_id, created_at) VALUES (?, ?, UTC_TIMESTAMP())')
                ->execute([self::bytes($ref), $session['id']]);
            return ['url' => $session['url']];
        });
    }

    /** Asks Stripe for the present state: after paying, when the message from Stripe is not here yet. */
    public function refresh(array $garden): array
    {
        $ids = $this->subscriptionIds($garden['id']);
        $last = $this->lastSession($garden['billing_ref']);
        if (is_string($last['subscription'] ?? null)) {
            $ids[] = $last['subscription'];
        }
        $withdrawUntil = 0;
        foreach (array_unique($ids) as $id) {
            $subscription = $this->update($id);
            if ($subscription['status'] !== 'canceled') {
                $withdrawUntil = max($withdrawUntil, self::withdrawUntil($subscription));
            }
        }
        return [
            'subscription' => Subscriptions::forGarden($this->db, $garden['id']),
            'withdraw_until' => $withdrawUntil > $this->now ? self::moment($withdrawUntil) : null,
        ];
    }

    /** Stripe's own page to change the payment method, see invoices, and stop. */
    public function portal(array $garden, mixed $language): array
    {
        $id = $this->subscriptionIds($garden['id'])[0] ?? throw new ApiError(404, 'no_subscription');
        $session = $this->stripe->post('billing_portal/sessions', [
            'customer' => $this->subscription($id)['customer'],
            'configuration' => $this->config['portal'],
            'return_url' => self::SITE . '/sync',
            'locale' => self::language($language),
        ]);
        return ['url' => $session['url']];
    }

    /** Changing your mind within 14 days: the subscription ends now and everything paid goes back. */
    public function withdraw(array $garden): array
    {
        $id = $this->subscriptionIds($garden['id'])[0] ?? throw new ApiError(404, 'no_subscription');
        $this->exclusive("sub|$id", function () use ($id): void {
            $subscription = $this->subscription($id);
            // Marked first: if anything below fails, repeating the request or the next message from Stripe finishes it.
            if (!isset($subscription['metadata']['withdrawn_at'])) {
                if ($this->now >= self::withdrawUntil($subscription) || $subscription['status'] === 'canceled') {
                    throw new ApiError(409, 'too_late');
                }
                $this->stripe->post("subscriptions/$id", ['metadata' => ['withdrawn_at' => (string) $this->now]]);
            }
            if ($subscription['status'] !== 'canceled') {
                $this->stripe->delete("subscriptions/$id");
            }
            $subscription = $this->subscription($id);
            $this->store($subscription);
            $this->refund($subscription);
        });
        return ['withdrawn_at' => self::moment($this->now), 'subscription' => Subscriptions::forGarden($this->db, $garden['id'])];
    }

    /** A message from Stripe. Any answer but 200 makes Stripe send it again later. */
    public function webhook(string $payload, string $signature): array
    {
        $event = StripeWebhook::verify($payload, $signature, (string) $this->config['webhook_secret'], $this->now);
        if ($event === null) {
            throw new ApiError(400, 'bad_signature');
        }
        $id = StripeWebhook::subscriptionId($event);
        if ($id !== null) {
            $this->update($id);
        }
        return ['ok' => true];
    }

    /**
     * Until when sync works for a subscription in this state, and whether it is paid again after that.
     * https://docs.stripe.com/billing/subscriptions/overview#subscription-statuses
     * @return array{0: DateTimeImmutable, 1: bool}
     */
    public static function access(array $subscription): array
    {
        $item = $subscription['items']['data'][0];
        $start = new DateTimeImmutable('@' . (int) $item['current_period_start']);
        $end = new DateTimeImmutable('@' . (int) $item['current_period_end']);
        $renews = !$subscription['cancel_at_period_end'] && $subscription['cancel_at'] === null;
        return match ($subscription['status']) {
            'active', 'trialing' => [$renews ? $end->modify(self::SLACK) : $end, $renews],
            // The period that is not paid has started already.
            'past_due' => [min($start->modify(self::GRACE), $end), $renews],
            'canceled' => [new DateTimeImmutable('@' . (int) min($subscription['ended_at'] ?? $subscription['canceled_at'], $end->getTimestamp())), false],
            // incomplete, incomplete_expired, unpaid, paused: this period is not paid.
            default => [$start, false],
        };
    }

    /** Asks Stripe what a subscription looks like now, and stores what that means for sync. */
    private function update(string $id): array
    {
        return $this->exclusive("sub|$id", function () use ($id): array {
            $subscription = $this->subscription($id);
            $this->store($subscription);
            if (isset($subscription['metadata']['withdrawn_at'])) {
                $this->refund($subscription);
            }
            return $subscription;
        });
    }

    private function store(array $subscription): void
    {
        $ref = $subscription['metadata']['billing_ref'] ?? null;
        if (is_string($ref)) {
            [$until, $renews] = self::access($subscription);
            Subscriptions::set($this->db, $ref, 'stripe', $subscription['id'], $until, $renews);
        }
    }

    /**
     * Pays back every payment of the subscription. A direct debit that is still on its way cannot be paid back yet;
     * Stripe's message that it arrived (invoice.paid) brings us here again.
     */
    private function refund(array $subscription): void
    {
        $invoices = $this->stripe->get('invoices', ['subscription' => $subscription['id'], 'status' => 'paid', 'limit' => 100]);
        foreach ($invoices['data'] as $invoice) {
            $payments = $this->stripe->get('invoice_payments', ['invoice' => $invoice['id'], 'status' => 'paid', 'limit' => 100]);
            foreach ($payments['data'] as $payment) {
                $intent = $payment['payment']['payment_intent'] ?? null;
                if (!is_string($intent)) {
                    continue;
                }
                try {
                    $this->stripe->post('refunds', ['payment_intent' => $intent, 'reason' => 'requested_by_customer'], "withdraw-$intent");
                } catch (StripeError $e) {
                    if ($e->stripeCode !== 'charge_already_refunded') {
                        throw $e;
                    }
                }
            }
        }
    }

    private function subscription(string $id): array
    {
        return $this->stripe->get("subscriptions/$id");
    }

    private static function withdrawUntil(array $subscription): int
    {
        return (new DateTimeImmutable('@' . (int) $subscription['start_date']))->setTime(0, 0)->modify(self::WITHDRAW)->getTimestamp();
    }

    private function lastSession(string $ref): ?array
    {
        $query = $this->db->prepare('SELECT session_id FROM stripe_checkout WHERE billing_ref = ?');
        $query->execute([self::bytes($ref)]);
        $id = $query->fetchColumn();
        return is_string($id) ? $this->stripe->get("checkout/sessions/$id") : null;
    }

    /** @return list<string> the newest first */
    private function subscriptionIds(string $gardenId): array
    {
        $query = $this->db->prepare("SELECT external_id FROM subscription WHERE garden_id = ? AND provider = 'stripe' ORDER BY access_until DESC");
        $query->execute([$gardenId]);
        return $query->fetchAll(PDO::FETCH_COLUMN);
    }

    /**
     * One at a time per name, so that an older answer of Stripe cannot overwrite a newer one.
     * @template T
     * @param callable(): T $fn
     * @return T
     */
    private function exclusive(string $name, callable $fn): mixed
    {
        $name = 'rjp_' . substr(hash('sha256', $name), 0, 40);
        $lock = $this->db->prepare('SELECT GET_LOCK(?, 20)');
        $lock->execute([$name]);
        if ((int) $lock->fetchColumn() !== 1) {
            throw new ApiError(503, 'busy');
        }
        try {
            return $fn();
        } finally {
            $release = $this->db->prepare('SELECT RELEASE_LOCK(?)');
            $release->execute([$name]);
            $release->fetchColumn();
        }
    }

    private static function language(mixed $language): string
    {
        return in_array($language, self::LANGUAGES, true) ? $language : 'auto';
    }

    private static function bytes(string $uuid): string
    {
        return (string) hex2bin(str_replace('-', '', $uuid));
    }

    private static function moment(int $time): string
    {
        return gmdate('Y-m-d\TH:i:s\Z', $time);
    }
}
