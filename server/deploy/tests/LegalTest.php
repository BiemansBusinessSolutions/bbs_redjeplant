<?php
// GET /v1/legal logic. Placeholder values only: real company details never go in this repo.
declare(strict_types=1);

require_once __DIR__ . '/../../site/src/Legal.php';

const LEGAL_OK = [
    'name' => ' Voorbeeld B.V. ',
    'kvk' => '00000000',
    'vat' => 'NL000000000B00',
    'address' => ['Voorbeeldstraat 1', '0000 AA Voorbeeldstad'],
    'email' => 'info@example.invalid',
];

test('legal: a valid config passes the known keys, trimmed', function () {
    $r = Legal::response(LEGAL_OK);
    assertSame(200, $r['status']);
    assertSame(['available', 'name', 'kvk', 'vat', 'email'], array_keys($r['body']));
    assertSame('Voorbeeld B.V.', $r['body']['name']);
});

test('legal: the address is never served', function () {
    assertTrue(!str_contains(json_encode(Legal::response(LEGAL_OK)), 'Voorbeeldstraat'));
});

test('legal: unknown keys are dropped', function () {
    $r = Legal::response(LEGAL_OK + ['password' => 'x', 'phone' => '0']);
    assertSame(200, $r['status']);
    assertTrue(!array_key_exists('password', $r['body']) && !array_key_exists('phone', $r['body']));
});

test('legal: only the name is required', function () {
    $r = Legal::response(['name' => 'Voorbeeld B.V.']);
    assertSame(['status' => 200, 'body' => ['available' => true, 'name' => 'Voorbeeld B.V.']], $r);
});

test('legal: missing or invalid config gives 503 without details', function () {
    $unavailable = ['status' => 503, 'body' => ['available' => false]];
    assertSame($unavailable, Legal::response(null));
    assertSame($unavailable, Legal::response(['kvk' => '00000000']));
    assertSame($unavailable, Legal::response(['name' => '']));
    assertSame($unavailable, Legal::response(['name' => 'Voorbeeld B.V.', 'kvk' => 12345678]));
    assertSame($unavailable, Legal::response(['name' => "Voorbeeld\nB.V."]));
    assertSame($unavailable, Legal::response(['name' => "Voorbeeld \xC3\x28"]));
    assertSame($unavailable, Legal::response(['name' => str_repeat('a', 401)]));
});

test('legal: finds the config in the nearest .deploy folder above the release', function () {
    $root = tempDir();
    mkdir("$root/.deploy");
    mkdir("$root/releases/abc/public/v1", 0777, true);
    assertSame(null, Legal::findConfig("$root/releases/abc/public/v1"));
    file_put_contents("$root/.deploy/legal.php", "<?php return ['name' => 'Voorbeeld B.V.'];");
    $file = Legal::findConfig("$root/releases/abc/public/v1");
    assertSame("$root/.deploy/legal.php", $file);
    assertSame(['name' => 'Voorbeeld B.V.'], Legal::load($file));
});

test('legal: a config that throws or returns no array loads as null', function () {
    $dir = tempDir();
    file_put_contents("$dir/bad.php", "<?php throw new RuntimeException('secret path');");
    file_put_contents("$dir/str.php", "<?php return 'x';");
    assertSame(null, Legal::load("$dir/bad.php"));
    assertSame(null, Legal::load("$dir/str.php"));
    assertSame(null, Legal::load(null));
});

test('legal: the example config is valid and holds placeholders only', function () {
    $r = Legal::response(Legal::load(__DIR__ . '/../../site/legal.example.php'));
    assertSame(200, $r['status']);
    assertSame('Voorbeeld B.V.', $r['body']['name']);
    assertSame('00000000', $r['body']['kvk']);
});
