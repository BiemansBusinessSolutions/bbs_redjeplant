<?php
declare(strict_types=1);

test('replay: first claim passes, second is refused', function () {
    $guard = new ReplayGuard(tempDir() . '/jti.json');
    $guard->claim('abc', TEST_NOW + 300, TEST_NOW);
    assertThrows(fn () => $guard->claim('abc', TEST_NOW + 300, TEST_NOW + 1), 401);
});

test('replay: seen ids persist across instances', function () {
    $file = tempDir() . '/jti.json';
    (new ReplayGuard($file))->claim('abc', TEST_NOW + 300, TEST_NOW);
    assertThrows(fn () => (new ReplayGuard($file))->claim('abc', TEST_NOW + 300, TEST_NOW), 401);
});

test('replay: expired entries are purged', function () {
    $file = tempDir() . '/jti.json';
    $guard = new ReplayGuard($file);
    $guard->claim('old', TEST_NOW + 10, TEST_NOW);
    $guard->claim('new', TEST_NOW + 1000, TEST_NOW + 500);
    $stored = json_decode(file_get_contents($file), true);
    assertSame(['new'], array_keys($stored));
});

test('replay: empty jti is refused', function () {
    $guard = new ReplayGuard(tempDir() . '/jti.json');
    assertThrows(fn () => $guard->claim('', TEST_NOW + 300, TEST_NOW), 401);
});

test('replay: overlong jti is refused', function () {
    $guard = new ReplayGuard(tempDir() . '/jti.json');
    assertThrows(fn () => $guard->claim(str_repeat('x', 300), TEST_NOW + 300, TEST_NOW), 401);
});
