<?php
// Google itself is played by a function; what it says is in $GLOBALS['google'][<token>].
declare(strict_types=1);

require_once __DIR__ . '/../src/GooglePlay.php';

function google(): GooglePlay
{
    openssl_pkey_export(makeKeyPair()['private'], $pem);
    return new GooglePlay(['client_email' => 'play@test.example', 'private_key' => $pem], static function (string $method, string $url): array {
        if (str_starts_with($url, 'https://oauth2.')) {
            return [200, '{"access_token":"x"}'];
        }
        if ($GLOBALS['google_down'] ?? false) {
            return [503, ''];
        }
        $GLOBALS['google_calls'][] = $method;
        $token = explode(':', basename($url))[0];
        if ($method === 'POST') {
            return ($GLOBALS['google_no_ack'] ?? false) ? [500, ''] : [204, ''];
        }
        $purchase = $GLOBALS['google'][$token] ?? null;
        return $purchase === null ? [404, ''] : [200, json_encode($purchase)];
    });
}

/** A new purchase at Google. @return string its token */
function buy(?string $ref, string $end = '+30 days', string $state = 'ACTIVE', bool $renews = true, array $more = []): string
{
    $token = 'token.' . bin2hex(random_bytes(20));
    $GLOBALS['google'][$token] = $more + [
        'subscriptionState' => "SUBSCRIPTION_STATE_$state",
        'acknowledgementState' => 'ACKNOWLEDGEMENT_STATE_PENDING',
        'externalAccountIdentifiers' => $ref === null ? [] : ['obfuscatedExternalAccountId' => $ref],
        'lineItems' => [['productId' => 'sync', 'expiryTime' => gmdate('Y-m-d\TH:i:s\Z', strtotime($end)), 'autoRenewingPlan' => ['autoRenewEnabled' => $renews]]],
    ];
    return $token;
}

/** A garden that never paid. @return array<string, mixed> as Garden::authenticate() gives it, with its token */
function freeGarden(): array
{
    db()->exec('DELETE FROM rate_limit');
    $token = newToken();
    assertSame(200, call('PUT', '/v1/sync/garden', $token)[0]);
    return Garden::authenticate(db(), "Bearer $token") + ['token' => $token];
}

function claim(array $garden, string $token, bool $move = false): string
{
    $GLOBALS['google_calls'] = [];
    try {
        GoogleBilling::claim(db(), google(), $garden, $token, $move);
        return 'ok';
    } catch (ApiError $e) {
        return $e->error;
    }
}

function paid(array $garden): string
{
    return Subscriptions::forGarden(db(), $garden['id'])['state'];
}

/** Sets the clock of the last question to Google back. */
function askedAgo(string $token, string $interval): void
{
    db()->prepare("UPDATE google_purchase SET checked_at = UTC_TIMESTAMP() - INTERVAL $interval WHERE external_id = ?")->execute([hash('sha256', $token)]);
}

test('google: a purchase opens the garden it was made for, and is acknowledged', function () {
    $g = freeGarden();
    $token = buy($g['billing_ref']);
    assertSame('ok', claim($g, $token));
    assertSame(['GET', 'POST'], $GLOBALS['google_calls']);
    $s = Subscriptions::forGarden(db(), $g['id']);
    assertSame(['active', 'google', true], [$s['state'], $s['provider'], $s['renews']]);
    assertSame('ok', claim($g, $token), 'again is harmless');
    assertSame(200, push(['token' => $g['token'], 'epoch' => $g['epoch']], [['id' => REC_A, 'base' => 0, 'data' => cipher()]])[0]);
});

test('google: a purchase that is unknown, pending or over does not open a garden', function () {
    $g = freeGarden();
    assertSame('unknown_purchase', claim($g, 'token.' . str_repeat('0', 40)));
    assertSame('payment_pending', claim($g, buy($g['billing_ref'], '+30 days', 'PENDING')));
    assertSame('ok', claim($g, buy($g['billing_ref'], '-1 day', 'EXPIRED', false)));
    assertSame(['GET'], $GLOBALS['google_calls'], 'nothing to acknowledge');
    assertSame('lapsed', paid($g));
});

test('google: a purchase works for one garden, and moves only when asked', function () {
    [$a, $b] = [freeGarden(), freeGarden()];
    $token = buy($a['billing_ref']);
    assertSame('other_garden', claim($b, $token), 'made for another one');
    assertSame('ok', claim($a, $token));
    assertSame('other_garden', claim($b, $token));
    assertSame('ok', claim($b, $token, true));
    assertSame(['none', 'active'], [paid($a), paid($b)]);
    // The first one is what Google has on file, but its device may not take the purchase back by itself.
    assertSame('other_garden', claim($a, $token));
    assertSame('ok', claim($b, $token));
});

test('google: refused, and so refunded, when the garden is paid for elsewhere', function () {
    $g = freeGarden();
    Subscriptions::set(db(), $g['billing_ref'], 'stripe', "sub_$g[billing_ref]", new DateTimeImmutable('+10 days'), true);
    assertSame('has_subscription', claim($g, buy($g['billing_ref'])));
    assertSame(['GET'], $GLOBALS['google_calls']);
    // Cancelled there, so changing over is fine.
    Subscriptions::set(db(), $g['billing_ref'], 'stripe', "sub_$g[billing_ref]", new DateTimeImmutable('+10 days'), false);
    assertSame('ok', claim($g, buy($g['billing_ref'])));
});

test('google: started again in the Play Store, it follows the subscription before it', function () {
    [$a, $b] = [freeGarden(), freeGarden()];
    $old = buy($a['billing_ref'], '+3 days', 'CANCELED', false);
    assertSame('ok', claim($a, $old));
    $new = buy(null, '+33 days', 'ACTIVE', true, ['linkedPurchaseToken' => $old]);
    assertSame('other_garden', claim($b, $new));
    assertSame('ok', claim($a, $new));
    $rows = db()->prepare('SELECT count(*) FROM subscription WHERE garden_id = ?');
    $rows->execute([$a['id']]);
    assertSame(1, (int) $rows->fetchColumn());
});

test('google: asked again once a day, and sooner when the period is over', function () {
    $g = freeGarden();
    $token = buy($g['billing_ref']);
    claim($g, $token);
    $refresh = static function (bool $now = false) use ($g): int {
        $GLOBALS['google_calls'] = [];
        GoogleBilling::refresh(db(), $g['id'], $now, google(...));
        return count($GLOBALS['google_calls']);
    };
    $GLOBALS['google'][$token]['acknowledgementState'] = 'ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED';
    assertSame(0, $refresh());
    askedAgo($token, '25 HOUR');
    assertSame(1, $refresh());
    assertSame(0, $refresh());

    // The next month was paid at Google; here the period just ended.
    db()->prepare('UPDATE subscription SET access_until = UTC_TIMESTAMP() - INTERVAL 1 MINUTE WHERE garden_id = ?')->execute([$g['id']]);
    assertSame(0, $refresh());
    askedAgo($token, '11 MINUTE');
    assertSame(1, $refresh());
    assertSame('active', paid($g));

    // A refund ends it at once.
    $GLOBALS['google'][$token]['subscriptionState'] = 'SUBSCRIPTION_STATE_EXPIRED';
    askedAgo($token, '10 SECOND');
    assertSame(1, $refresh(true));
    assertSame('lapsed', paid($g));
    assertSame(false, Subscriptions::forGarden(db(), $g['id'])['renews']);
});

test('google: a payment on hold stops access, and is asked about until it comes through', function () {
    $g = freeGarden();
    $token = buy($g['billing_ref'], '-1 hour', 'ON_HOLD');
    claim($g, $token);
    assertSame(['lapsed', true], [paid($g), Subscriptions::forGarden(db(), $g['id'])['renews']]);
    $GLOBALS['google'][$token]['subscriptionState'] = 'SUBSCRIPTION_STATE_ACTIVE';
    $GLOBALS['google'][$token]['lineItems'][0]['expiryTime'] = gmdate('Y-m-d\TH:i:s\Z', time() + 86400);
    askedAgo($token, '11 MINUTE');
    GoogleBilling::refresh(db(), $g['id'], false, google(...));
    assertSame('active', paid($g));
});

test('google: trouble at Google changes nothing', function () {
    $g = freeGarden();
    $token = buy($g['billing_ref']);
    claim($g, $token);
    askedAgo($token, '2 DAY');
    $GLOBALS['google_down'] = true;
    GoogleBilling::refresh(db(), $g['id'], false, google(...));
    $GLOBALS['google_down'] = false;
    assertSame('active', paid($g));
    // Also without a key on the server.
    askedAgo($token, '2 DAY');
    assertSame('active', call('GET', '/v1/sync/garden', $g['token'])[1]['subscription']['state']);
});

test('google: an acknowledgement that failed is tried again within the 3 days', function () {
    $g = freeGarden();
    $token = buy($g['billing_ref']);
    $GLOBALS['google_no_ack'] = true;
    assertSame('ok', claim($g, $token));
    $GLOBALS['google_no_ack'] = false;
    askedAgo($token, '25 HOUR');
    $GLOBALS['google_calls'] = [];
    GoogleBilling::refresh(db(), $g['id'], false, google(...));
    assertSame(['GET', 'POST'], $GLOBALS['google_calls']);
});

test('google: a garden that is paid for but was not opened for a year stays', function () {
    $g = freeGarden();
    $token = buy($g['billing_ref']);
    claim($g, $token);
    db()->prepare('UPDATE subscription SET access_until = UTC_TIMESTAMP() - INTERVAL 13 MONTH WHERE garden_id = ?')->execute([$g['id']]);
    askedAgo($token, '6 DAY');
    GoogleBilling::refreshQuiet(db(), google(...));
    assertSame('active', paid($g));
});

test('google: the token goes when the garden goes', function () {
    $g = freeGarden();
    claim($g, buy($g['billing_ref'], '+30 days', 'ACTIVE', false));
    $count = static fn (): int => (int) db()->query('SELECT count(*) FROM google_purchase')->fetchColumn();
    $before = $count();
    assertSame(200, call('DELETE', '/v1/sync/garden', $g['token'])[0]);
    assertSame($before - 1, $count());
});

test('google: the endpoint', function () {
    $g = freeGarden();
    $path = '/v1/billing/google';
    assertSame([405, ['error' => 'method_not_allowed']], call('PUT', $path, $g['token']));
    assertSame([401, ['error' => 'unknown_garden']], call('POST', $path, newToken(), ['token' => 'x']));
    assertSame([400, ['error' => 'bad_request']], call('POST', $path, $g['token'], ['token' => 'x']));
    // The test server has no key for Google.
    assertSame([200, ['available' => false]], call('GET', $path));
    assertSame([503, ['error' => 'not_configured']], call('POST', $path, $g['token'], ['token' => 'token.' . str_repeat('0', 40)]));
    assertSame([404, ['error' => 'not_found']], call('GET', '/v1/billing/nothing'));
});
