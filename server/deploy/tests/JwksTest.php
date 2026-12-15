<?php
declare(strict_types=1);

function countingFetch(array &$calls, string|Throwable $result): Closure
{
    return function () use (&$calls, $result): string {
        $calls[] = true;
        if ($result instanceof Throwable) {
            throw $result;
        }
        return $result;
    };
}

const JWKS_JSON = '{"keys":[{"kty":"RSA","kid":"k1","n":"AQAB","e":"AQAB"}]}';

test('jwks: fetched once within the ttl', function () {
    $calls = [];
    $jwks = new Jwks(tempDir() . '/jwks.json', countingFetch($calls, JWKS_JSON));
    assertSame('k1', $jwks->get(TEST_NOW)['keys'][0]['kid']);
    $jwks->get(TEST_NOW + 3599);
    assertSame(1, count($calls));
});

test('jwks: cache survives a new instance', function () {
    $calls = [];
    $file = tempDir() . '/jwks.json';
    (new Jwks($file, countingFetch($calls, JWKS_JSON)))->get(TEST_NOW);
    (new Jwks($file, countingFetch($calls, JWKS_JSON)))->get(TEST_NOW + 10);
    assertSame(1, count($calls));
});

test('jwks: refetched after the ttl', function () {
    $calls = [];
    $jwks = new Jwks(tempDir() . '/jwks.json', countingFetch($calls, JWKS_JSON));
    $jwks->get(TEST_NOW);
    $jwks->get(TEST_NOW + 3601);
    assertSame(2, count($calls));
});

test('jwks: refresh is refused within the floor', function () {
    $calls = [];
    $jwks = new Jwks(tempDir() . '/jwks.json', countingFetch($calls, JWKS_JSON));
    $jwks->get(TEST_NOW);
    assertSame(null, $jwks->refreshIfAllowed(TEST_NOW + 59));
    assertSame(1, count($calls));
    assertTrue(is_array($jwks->refreshIfAllowed(TEST_NOW + 61)));
    assertSame(2, count($calls));
});

test('jwks: fetch failure without cache is a 502', function () {
    $calls = [];
    $jwks = new Jwks(tempDir() . '/jwks.json', countingFetch($calls, new RuntimeException('down')));
    assertThrows(fn () => $jwks->get(TEST_NOW), 502);
});

test('jwks: invalid json from the fetch is a 502', function () {
    $calls = [];
    $jwks = new Jwks(tempDir() . '/jwks.json', countingFetch($calls, '{"nokeys":1}'));
    assertThrows(fn () => $jwks->get(TEST_NOW), 502);
});

test('jwks: fetch failure with a stale cache returns the stale keys', function () {
    $calls = [];
    $file = tempDir() . '/jwks.json';
    (new Jwks($file, countingFetch($calls, JWKS_JSON)))->get(TEST_NOW);
    $stale = new Jwks($file, countingFetch($calls, new RuntimeException('down')));
    assertSame('k1', $stale->get(TEST_NOW + 4000)['keys'][0]['kid']);
});
