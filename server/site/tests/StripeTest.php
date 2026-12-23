<?php
// Paying with Stripe, against a small stand-in for the Stripe API that keeps subscriptions in memory.
declare(strict_types=1);

const STRIPE_CONFIG = ['secret_key' => 'rk_test_x', 'webhook_secret' => 'whsec_x', 'price' => 'price_x', 'tax_rate' => 'txr_x', 'portal' => 'bpc_x', 'portal_login' => 'https://billing.stripe.com/p/login/x'];

final class FakeStripe
{
    public array $subscriptions = [];
    public array $sessions = [];
    /** @var array<string, string> invoice => status */
    public array $invoices = [];
    public array $refunded = [];
    /** @var list<array{0: string, 1: string, 2: array}> */
    public array $calls = [];
    public ?string $failOn = null;

    public function __construct(public int $now)
    {
    }

    public function billing(): StripeBilling
    {
        return new StripeBilling(db(), new StripeClient('rk_test_x', $this->send(...)), STRIPE_CONFIG, $this->now);
    }

    /** The visitor pays the open session. */
    public function pay(array $garden, string $id): string
    {
        $sub = 'sub_' . bin2hex(random_bytes(6));
        $this->subscriptions[$sub] = [
            'id' => $sub, 'object' => 'subscription', 'status' => 'active', 'customer' => 'cus_x', 'start_date' => $this->now,
            'metadata' => ['billing_ref' => $garden['billing_ref']], 'cancel_at_period_end' => false, 'cancel_at' => null, 'canceled_at' => null, 'ended_at' => null,
            'items' => ['data' => [['current_period_start' => $this->now, 'current_period_end' => $this->now + 30 * 86400]]],
        ];
        $this->sessions[$id] = ['status' => 'complete', 'url' => null, 'subscription' => $sub] + $this->sessions[$id];
        $this->invoices[$sub] = 'paid';
        return $sub;
    }

    private function send(string $method, string $url, array $headers, ?string $body): array
    {
        $path = substr((string) parse_url($url, PHP_URL_PATH), 4);
        parse_str($body ?? (string) parse_url($url, PHP_URL_QUERY), $in);
        $this->calls[] = [$method, $path, $in];
        if ($this->failOn === "$method " . explode('/', $path)[0]) {
            return [500, '{}'];
        }
        [$kind, $id] = array_pad(explode('/', $path, 2), 2, '');
        if ($path === 'checkout/sessions') {
            $id = 'cs_' . count($this->sessions);
            return $this->ok($this->sessions[$id] = ['id' => $id, 'object' => 'checkout.session', 'status' => 'open', 'url' => "https://checkout.stripe.com/$id", 'subscription' => null]);
        }
        if ($kind === 'checkout') {
            return $this->ok($this->sessions[substr($id, 9)]);
        }
        if ($kind === 'subscriptions') {
            if ($method === 'POST') {
                $this->subscriptions[$id]['metadata'] = $in['metadata'] + $this->subscriptions[$id]['metadata'];
            } elseif ($method === 'DELETE') {
                $this->subscriptions[$id] = ['status' => 'canceled', 'canceled_at' => $this->now, 'ended_at' => $this->now] + $this->subscriptions[$id];
            }
            return $this->ok($this->subscriptions[$id]);
        }
        if ($kind === 'invoices') {
            return $this->ok(['data' => ($this->invoices[$in['subscription']] ?? '') === $in['status'] ? [['id' => "in_$in[subscription]"]] : []]);
        }
        if ($kind === 'invoice_payments') {
            return $this->ok(['data' => [['payment' => ['type' => 'payment_intent', 'payment_intent' => "pi_$in[invoice]"]]]]);
        }
        if ($kind === 'refunds') {
            if (in_array($in['payment_intent'], $this->refunded, true)) {
                return [400, '{"error":{"code":"charge_already_refunded"}}'];
            }
            $this->refunded[] = $in['payment_intent'];
            return $this->ok(['id' => 're_x']);
        }
        if ($kind === 'billing_portal') {
            return $this->ok(['url' => 'https://billing.stripe.com/p/session/x']);
        }
        return $path === 'prices/price_x' ? $this->ok(['unit_amount' => 200, 'currency' => 'eur', 'recurring' => ['interval' => 'month']]) : [404, '{}'];
    }

    private function ok(array $data): array
    {
        return [200, (string) json_encode($data)];
    }
}

/** A garden that never had a subscription. */
function newGarden(): array
{
    return Garden::create(db(), 'Bearer ' . newToken(), '192.0.2.' . random_int(1, 254));
}

function state(array $garden): array
{
    return Subscriptions::forGarden(db(), $garden['id']);
}

function message(FakeStripe $stripe, array $object, ?int $time = null, string $secret = 'whsec_x'): array
{
    $time ??= $stripe->now;
    $payload = (string) json_encode(['type' => 'x', 'data' => ['object' => $object]]);
    return $stripe->billing()->webhook($payload, "t=$time,v1=" . hash_hmac('sha256', "$time.$payload", $secret));
}

function refused(int $status, string $error, callable $fn): void
{
    try {
        $fn();
    } catch (ApiError $e) {
        assertSame([$status, $error], [$e->status, $e->error]);
        return;
    }
    throw new AssertionError("expected $status $error, nothing thrown");
}

test('stripe: paying makes the garden active, before any message from Stripe', function () {
    $stripe = new FakeStripe(time());
    $garden = newGarden();
    $url = $stripe->billing()->checkout($garden, 'nl')['url'];
    assertSame('https://checkout.stripe.com/cs_0', $url);
    $sent = $stripe->calls[0][2];
    assertSame([$garden['billing_ref'], $garden['billing_ref'], 'nl'], [$sent['client_reference_id'], $sent['subscription_data']['metadata']['billing_ref'], $sent['locale']]);
    assertTrue(!str_contains((string) json_encode($stripe->calls), bin2hex($garden['id'])), 'Stripe got the garden id');
    assertSame('none', state($garden)['state']);
    $stripe->pay($garden, 'cs_0');
    $answer = $stripe->billing()->refresh($garden);
    assertSame(['active', 'stripe', true], [$answer['subscription']['state'], $answer['subscription']['provider'], $answer['subscription']['renews']]);
    assertTrue(strtotime($answer['withdraw_until']) >= $stripe->now + 14 * 86400);
});

test('stripe: nobody gets two subscriptions', function () {
    $stripe = new FakeStripe(time());
    $garden = newGarden();
    $first = $stripe->billing()->checkout($garden, 'nl');
    assertSame($first, $stripe->billing()->checkout($garden, 'en'));
    assertSame(1, count($stripe->sessions));
    // Paid, but nothing told us yet.
    $stripe->pay($garden, 'cs_0');
    refused(409, 'has_subscription', fn () => $stripe->billing()->checkout($garden, 'nl'));
    assertSame('active', state($garden)['state']);
    // Bought in an app store.
    $other = newGarden();
    Subscriptions::set(db(), $other['billing_ref'], 'google', 'g-' . $other['billing_ref'], new DateTimeImmutable('+5 days'), false);
    refused(409, 'has_subscription', fn () => $stripe->billing()->checkout($other, 'nl'));
    // A gift does not stand in the way.
    $tester = newGarden();
    Subscriptions::set(db(), $tester['billing_ref'], 'gift', $tester['billing_ref'], new DateTimeImmutable('+5 days'), false);
    assertSame(['url'], array_keys($stripe->billing()->checkout($tester, 'nl')));
});

test('stripe: a payment that is late blocks a second subscription, one that ended does not', function () {
    $stripe = new FakeStripe(time());
    $garden = newGarden();
    $stripe->billing()->checkout($garden, 'nl');
    $sub = $stripe->pay($garden, 'cs_0');
    $stripe->subscriptions[$sub]['status'] = 'past_due';
    $stripe->subscriptions[$sub]['items']['data'][0]['current_period_start'] = $stripe->now - 20 * 86400;
    $stripe->billing()->refresh($garden);
    assertSame(['lapsed', true], [state($garden)['state'], state($garden)['renews']]);
    refused(409, 'has_subscription', fn () => $stripe->billing()->checkout($garden, 'nl'));
    $stripe->subscriptions[$sub]['status'] = 'canceled';
    $stripe->subscriptions[$sub]['ended_at'] = $stripe->now - 60;
    assertSame('https://checkout.stripe.com/cs_1', $stripe->billing()->checkout($garden, 'nl')['url']);
});

test('stripe: messages need a good signature, and then only point at the subscription', function () {
    $stripe = new FakeStripe(time());
    $garden = newGarden();
    $stripe->billing()->checkout($garden, 'nl');
    $sub = $stripe->pay($garden, 'cs_0');
    $object = ['object' => 'subscription', 'id' => $sub, 'status' => 'canceled'];
    refused(400, 'bad_signature', fn () => message($stripe, $object, secret: 'whsec_y'));
    refused(400, 'bad_signature', fn () => message($stripe, $object, $stripe->now - 301));
    refused(400, 'bad_signature', fn () => $stripe->billing()->webhook('{}', ''));
    assertSame('none', state($garden)['state']);
    // An old message that says "canceled": Stripe itself says it is active.
    message($stripe, $object);
    assertSame('active', state($garden)['state']);
    foreach ([['object' => 'invoice', 'parent' => ['subscription_details' => ['subscription' => $sub]]], ['object' => 'checkout.session', 'subscription' => $sub]] as $other) {
        $stripe->subscriptions[$sub]['cancel_at_period_end'] = !$stripe->subscriptions[$sub]['cancel_at_period_end'];
        message($stripe, $other);
        assertSame(!$stripe->subscriptions[$sub]['cancel_at_period_end'], state($garden)['renews']);
    }
    // Not ours, or of a garden that is gone.
    assertSame(['ok' => true], message($stripe, ['object' => 'charge', 'id' => 'ch_x']));
    $stripe->subscriptions[$sub]['metadata'] = [];
    assertSame(['ok' => true], message($stripe, $object));
});

test('stripe: how long sync works in every state', function () {
    $day = 86400;
    $sub = ['status' => 'active', 'cancel_at_period_end' => false, 'cancel_at' => null, 'canceled_at' => null, 'ended_at' => null,
        'items' => ['data' => [['current_period_start' => 100 * $day, 'current_period_end' => 130 * $day]]]];
    $at = static function (array $change) use ($sub, $day): array {
        [$until, $renews] = StripeBilling::access($change + $sub);
        return [$until->getTimestamp() / $day, $renews];
    };
    assertSame([131, true], $at([]));
    assertSame([130, false], $at(['cancel_at_period_end' => true]));
    assertSame([130, false], $at(['cancel_at' => 130 * $day]));
    assertSame([114, true], $at(['status' => 'past_due']));
    assertSame([110, false], $at(['status' => 'canceled', 'ended_at' => 110 * $day]));
    foreach (['incomplete', 'incomplete_expired', 'unpaid', 'paused'] as $status) {
        assertSame([100, false], $at(['status' => $status]));
    }
});

test('stripe: changing your mind ends it and pays everything back, once', function () {
    $stripe = new FakeStripe(time());
    $garden = newGarden();
    refused(404, 'no_subscription', fn () => $stripe->billing()->withdraw($garden));
    $stripe->billing()->checkout($garden, 'nl');
    $sub = $stripe->pay($garden, 'cs_0');
    $stripe->billing()->refresh($garden);
    $answer = $stripe->billing()->withdraw($garden);
    assertSame(['lapsed', false], [$answer['subscription']['state'], $answer['subscription']['renews']]);
    assertSame(["pi_in_$sub"], $stripe->refunded);
    $stripe->billing()->withdraw($garden);
    message($stripe, ['object' => 'subscription', 'id' => $sub]);
    assertSame(["pi_in_$sub"], $stripe->refunded);
    assertSame(null, $stripe->billing()->refresh($garden)['withdraw_until']);
});

test('stripe: a direct debit still on its way is paid back when it arrives, and a failed refund is tried again', function () {
    $stripe = new FakeStripe(time());
    $garden = newGarden();
    $stripe->billing()->checkout($garden, 'nl');
    $sub = $stripe->pay($garden, 'cs_0');
    $stripe->billing()->refresh($garden);
    $stripe->invoices[$sub] = 'open';
    $stripe->billing()->withdraw($garden);
    assertSame([], $stripe->refunded);
    $stripe->invoices[$sub] = 'paid';
    $paid = ['object' => 'invoice', 'parent' => ['subscription_details' => ['subscription' => $sub]]];
    $stripe->failOn = 'POST refunds';
    try {
        message($stripe, $paid);
        throw new AssertionError('a failed refund was not reported');
    } catch (StripeError) {
    }
    $stripe->failOn = null;
    message($stripe, $paid);
    assertSame(["pi_in_$sub"], $stripe->refunded);
});

test('stripe: after 14 days it is too late to change your mind', function () {
    $stripe = new FakeStripe(time());
    $garden = newGarden();
    $stripe->billing()->checkout($garden, 'nl');
    $sub = $stripe->pay($garden, 'cs_0');
    $stripe->billing()->refresh($garden);
    $stripe->subscriptions[$sub]['start_date'] = $stripe->now - 13 * 86400;
    assertTrue($stripe->billing()->refresh($garden)['withdraw_until'] !== null);
    $stripe->subscriptions[$sub]['start_date'] = $stripe->now - 16 * 86400;
    refused(409, 'too_late', fn () => $stripe->billing()->withdraw($garden));
    assertSame([null, 'active'], [$stripe->billing()->refresh($garden)['withdraw_until'], state($garden)['state']]);
});

test('stripe: the portal opens for who paid here', function () {
    $stripe = new FakeStripe(time());
    $garden = newGarden();
    refused(404, 'no_subscription', fn () => $stripe->billing()->portal($garden, 'nl'));
    $stripe->billing()->checkout($garden, 'nl');
    $stripe->pay($garden, 'cs_0');
    $stripe->billing()->refresh($garden);
    assertSame(['url' => 'https://billing.stripe.com/p/session/x'], $stripe->billing()->portal($garden, 'xx'));
    assertSame(['cus_x', 'bpc_x', 'auto'], array_values(array_intersect_key(end($stripe->calls)[2], ['customer' => 1, 'configuration' => 1, 'locale' => 1])));
});

test('stripe: over HTTP it asks for the code, and says so when it is not set up', function () {
    assertSame([503, ['error' => 'not_configured']], call('GET', '/v1/billing/stripe/price'));
    file_put_contents(getenv('RJP_API_ROOT') . '/.deploy/stripe.php', '<?php return ' . var_export(STRIPE_CONFIG, true) . ';');
    assertSame([401, ['error' => 'unknown_garden']], call('POST', '/v1/billing/stripe/checkout', newToken(), []));
    assertSame([400, ['error' => 'bad_signature']], call('POST', '/v1/billing/stripe/webhook', null, '{}', ['Stripe-Signature: t=1,v1=0']));
    assertSame(404, call('GET', '/v1/billing/stripe/checkout')[0]);
    assertSame(404, call('POST', '/v1/billing/other')[0]);
});
