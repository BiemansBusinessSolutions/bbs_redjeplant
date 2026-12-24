<?php
declare(strict_types=1);

require_once __DIR__ . '/../../site/src/GooglePlay.php';

const PLAY_TOKEN = 'abcdefghijklmnopqrstuvwx.AO-J1Oz_test';

function playPurchase(array $override = [], array $item = []): array
{
    return $override + [
        'kind' => 'androidpublisher#subscriptionPurchaseV2',
        'subscriptionState' => 'SUBSCRIPTION_STATE_ACTIVE',
        'acknowledgementState' => 'ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED',
        'externalAccountIdentifiers' => ['obfuscatedExternalAccountId' => 'abc123'],
        'lineItems' => [$item + [
            'productId' => 'sync',
            'expiryTime' => gmdate('Y-m-d\TH:i:s.123\Z', TEST_NOW + 1000),
            'autoRenewingPlan' => ['autoRenewEnabled' => true],
        ]],
    ];
}

/** A GooglePlay whose requests are answered by $answer(method, url, body); all requests land in $seen. */
function fakePlay(array &$seen, callable $answer): GooglePlay
{
    openssl_pkey_export(makeKeyPair()['private'], $pem);
    return new GooglePlay(['client_email' => 'play@test.example', 'private_key' => $pem], function ($method, $url, $headers, $body) use (&$seen, $answer) {
        $seen[] = [$method, $url, $headers, $body];
        return $url === 'https://oauth2.googleapis.com/token' ? [200, '{"access_token":"at-1","expires_in":3599}'] : $answer($method, $url, $body);
    });
}

test('play: an active subscription is paid until its end', function () {
    $state = GooglePlay::read(playPurchase(), TEST_NOW);
    assertSame(['status' => 'active', 'paid' => true, 'period_end' => TEST_NOW + 1000, 'renews' => true, 'replaces' => null,
        'account' => 'abc123', 'acknowledge' => false, 'test' => false], $state);
});

test('play: a cancelled subscription stays paid until its end, then it has ended', function () {
    $purchase = playPurchase(['subscriptionState' => 'SUBSCRIPTION_STATE_CANCELED'], ['autoRenewingPlan' => []]);
    $state = GooglePlay::read($purchase, TEST_NOW);
    assertSame(['cancelled', true, false], [$state['status'], $state['paid'], $state['renews']]);
    $later = GooglePlay::read($purchase, TEST_NOW + 1000);
    assertSame(['ended', false], [$later['status'], $later['paid']]);
});

test('play: only active, grace and cancelled are paid', function () {
    $paid = [];
    foreach (['ACTIVE', 'IN_GRACE_PERIOD', 'CANCELED', 'PENDING', 'ON_HOLD', 'PAUSED', 'EXPIRED', 'PENDING_PURCHASE_CANCELED', 'NEW_ONE'] as $name) {
        $state = GooglePlay::read(playPurchase(['subscriptionState' => "SUBSCRIPTION_STATE_$name", 'acknowledgementState' => 'ACKNOWLEDGEMENT_STATE_PENDING']), TEST_NOW);
        assertSame($state['paid'], $state['acknowledge'], $name);
        if ($state['paid']) {
            $paid[] = $name;
        }
    }
    assertSame(['ACTIVE', 'IN_GRACE_PERIOD', 'CANCELED'], $paid);
});

test('play: a purchase of another product or without a state is worth nothing', function () {
    assertSame(null, GooglePlay::read(playPurchase([], ['productId' => 'other']), TEST_NOW));
    assertSame(null, GooglePlay::read([], TEST_NOW));
    assertSame(false, GooglePlay::read(playPurchase(['subscriptionState' => null]), TEST_NOW)['paid']);
});

test('play: a payment that is still pending has no end yet', function () {
    $state = GooglePlay::read(['subscriptionState' => 'SUBSCRIPTION_STATE_PENDING'], TEST_NOW);
    assertSame(['pending', false, 0], [$state['status'], $state['paid'], $state['period_end']]);
});

test('play: asks Google with a signed request, and acknowledges', function () {
    $seen = [];
    $play = fakePlay($seen, fn ($method) => $method === 'POST' ? [204, ''] : [200, json_encode(playPurchase(['acknowledgementState' => 'ACKNOWLEDGEMENT_STATE_PENDING', 'testPurchase' => new stdClass()]))]);
    $state = $play->subscription(PLAY_TOKEN, TEST_NOW);
    assertSame([true, true], [$state['acknowledge'], $state['test']]);
    $play->acknowledge(PLAY_TOKEN);
    assertSame(3, count($seen), 'one access token for both');

    parse_str($seen[0][3], $form);
    assertSame('urn:ietf:params:oauth:grant-type:jwt-bearer', $form['grant_type']);
    [$header, $claims, $signature] = explode('.', $form['assertion']);
    $decode = fn (string $part) => base64_decode(strtr($part, '-_', '+/'));
    assertSame('https://www.googleapis.com/auth/androidpublisher', json_decode($decode($claims), true)['scope']);
    $public = openssl_pkey_get_details(makeKeyPair()['private'])['key'];
    assertSame(1, openssl_verify("$header.$claims", $decode($signature), $public, OPENSSL_ALGO_SHA256));

    $base = 'https://androidpublisher.googleapis.com/androidpublisher/v3/applications/nl.redjeplant.app/purchases/';
    assertSame(['GET', $base . 'subscriptionsv2/tokens/' . PLAY_TOKEN], array_slice($seen[1], 0, 2));
    assertSame(['POST', $base . 'subscriptions/sync/tokens/' . PLAY_TOKEN . ':acknowledge'], array_slice($seen[2], 0, 2));
    assertTrue(in_array('Authorization: Bearer at-1', $seen[1][2], true));
});

test('play: an unknown token is null, trouble at Google is an error', function () {
    foreach ([400, 404, 410] as $status) {
        $seen = [];
        assertSame(null, fakePlay($seen, fn () => [$status, '{}'])->subscription(PLAY_TOKEN, TEST_NOW));
    }
    foreach ([[401, '{}'], [500, ''], [200, 'oops']] as $answer) {
        $seen = [];
        $error = null;
        try {
            fakePlay($seen, fn () => $answer)->subscription(PLAY_TOKEN, TEST_NOW);
        } catch (GooglePlayError $e) {
            $error = $e->getMessage();
        }
        assertTrue($error !== null && !str_contains($error, PLAY_TOKEN));
    }
});

test('play: something that cannot be a token never reaches Google', function () {
    $seen = [];
    $play = fakePlay($seen, fn () => [200, '{}']);
    foreach (['', 'short', PLAY_TOKEN . '/../x', PLAY_TOKEN . "\n", str_repeat('a', 1001)] as $bad) {
        assertSame(null, $play->subscription($bad, TEST_NOW));
    }
    assertSame([], $seen);
    assertSame(false, GooglePlay::isToken(['x']));
});
