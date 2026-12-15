<?php
declare(strict_types=1);

function jwks(): array
{
    return ['keys' => [makeKeyPair()['jwk']]];
}

function token(array $claims = [], array $header = []): string
{
    return signJwt(array_merge(['alg' => 'RS256', 'typ' => 'JWT', 'kid' => 'test-kid'], $header), goodClaims($claims), makeKeyPair()['private']);
}

function verify(string $token, int $now = TEST_NOW): array
{
    return Jwt::verify($token, jwks(), expectedClaims(), $now);
}

test('jwt: valid token returns claims', function () {
    $claims = verify(token(['sha' => str_repeat('b2', 20)]));
    assertSame(str_repeat('b2', 20), $claims['sha']);
});

test('jwt: aud may be an array containing the audience', function () {
    verify(token(['aud' => ['other', 'https://redjeplant.nl/deploy-hook']]));
    assertTrue(true);
});

test('jwt: numeric repository ids are accepted', function () {
    verify(token(['repository_id' => 1497529178, 'repository_owner_id' => 357841332]));
    assertTrue(true);
});

test('jwt: rejects alg none', function () {
    $t = b64url(json_encode(['alg' => 'none', 'kid' => 'test-kid'])) . '.' . b64url(json_encode(goodClaims())) . '.';
    assertThrows(fn () => verify($t), 401);
});

test('jwt: rejects alg HS256 keyed with the public key', function () {
    $pem = Jwt::jwkToPem(makeKeyPair()['jwk']);
    $input = b64url(json_encode(['alg' => 'HS256', 'kid' => 'test-kid'])) . '.' . b64url(json_encode(goodClaims()));
    $t = $input . '.' . b64url(hash_hmac('sha256', $input, $pem, true));
    assertThrows(fn () => verify($t), 401);
});

test('jwt: rejects unknown kid', function () {
    assertThrows(fn () => verify(token([], ['kid' => 'other'])), 401);
});

test('jwt: rejects a token signed by another key', function () {
    $other = makeKeyPair('other-kid');
    $t = signJwt(['alg' => 'RS256', 'kid' => 'test-kid'], goodClaims(), $other['private']);
    assertThrows(fn () => verify($t), 401);
});

test('jwt: rejects a tampered payload', function () {
    [$h, $p, $s] = explode('.', token());
    $payload = json_decode(base64_decode(strtr($p, '-_', '+/')), true);
    $payload['sha'] = str_repeat('c3', 20);
    assertThrows(fn () => verify("$h." . b64url(json_encode($payload)) . ".$s"), 401);
});

test('jwt: rejects malformed base64', function () {
    [$h, $p, $s] = explode('.', token());
    assertThrows(fn () => verify("$h.$p.$s*"), 401);
    assertThrows(fn () => verify("$h.$p=.$s"), 401);
});

test('jwt: rejects wrong segment counts', function () {
    [$h, $p, $s] = explode('.', token());
    assertThrows(fn () => verify("$h.$p"), 401);
    assertThrows(fn () => verify("$h.$p.$s.$s"), 401);
    assertThrows(fn () => verify(''), 401);
});

foreach ([
    'iss' => 'https://evil.example',
    'aud' => 'https://evil.example',
    'repository_id' => '1',
    'repository_owner_id' => '2',
    'ref' => 'refs/heads/feature',
    'environment' => 'staging',
    'job_workflow_ref' => TEST_REPO . '/.github/workflows/other.yml@refs/heads/main',
    'event_name' => 'pull_request',
] as $claim => $bad) {
    test("jwt: rejects wrong $claim", function () use ($claim, $bad) {
        assertThrows(fn () => verify(token([$claim => $bad])), 401);
    });
    test("jwt: rejects missing $claim", function () use ($claim) {
        $claims = goodClaims();
        unset($claims[$claim]);
        $t = signJwt(['alg' => 'RS256', 'kid' => 'test-kid'], $claims, makeKeyPair()['private']);
        assertThrows(fn () => verify($t), 401);
    });
}

test('jwt: rejects aud array without the audience', function () {
    assertThrows(fn () => verify(token(['aud' => ['a', 'b']])), 401);
});

test('jwt: rejects expired token beyond leeway', function () {
    assertThrows(fn () => verify(token(['exp' => TEST_NOW - 61])), 401);
});

test('jwt: accepts expiry within leeway', function () {
    verify(token(['exp' => TEST_NOW - 30]));
    assertTrue(true);
});

test('jwt: rejects nbf in the future beyond leeway', function () {
    assertThrows(fn () => verify(token(['nbf' => TEST_NOW + 61])), 401);
});

test('jwt: rejects iat older than 600 seconds', function () {
    assertThrows(fn () => verify(token(['iat' => TEST_NOW - 601])), 401);
});

test('jwt: rejects non-numeric time claims', function () {
    assertThrows(fn () => verify(token(['exp' => 'never'])), 401);
});

test('jwt: jwkToPem round-trips a signature', function () {
    $pair = makeKeyPair();
    openssl_sign('hello', $sig, $pair['private'], OPENSSL_ALGO_SHA256);
    assertSame(1, openssl_verify('hello', $sig, Jwt::jwkToPem($pair['jwk']), OPENSSL_ALGO_SHA256));
});
