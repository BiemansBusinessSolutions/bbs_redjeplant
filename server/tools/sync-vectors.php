<?php
// Makes shared/conformance/sync/crypto.json with PHP's libsodium, so that the apps are tested against libsodium
// itself. The input is fixed, so it gives the same file every time:
//   php server/tools/sync-vectors.php > shared/conformance/sync/crypto.json
declare(strict_types=1);

$plants = file(__DIR__ . '/../../shared/sync/plants.txt', FILE_IGNORE_NEW_LINES);

function vector(array $plants, string $entropy, array $rows, string $photoId, string $jpeg): array
{
    $code = $entropy . hash('sha256', $entropy, true)[0];
    $bits = implode('', array_map(static fn (string $c) => sprintf('%08b', ord($c)), str_split($code)));
    $names = array_map(static fn (string $b) => $plants[bindec($b)], str_split($bits, 10));
    $root = sodium_crypto_pwhash(32, $entropy, 'redjeplant-sync1', 3, 64 * 1024 * 1024, SODIUM_CRYPTO_PWHASH_ALG_ARGON2ID13);
    $key = static fn (int $id, int $length = 32): string => sodium_crypto_kdf_derive_from_key($length, $id, 'rjp_sync', $root);
    $records = [];
    foreach ($rows as $i => [$version, $id, $json]) {
        $name = sodium_crypto_generichash($id, $key(4), 16);
        $plain = str_pad($json, intdiv(strlen($json) + 255, 256) * 256, ' ');
        $nonce = substr(hash('sha256', "nonce $i", true), 0, 24);
        $records[] = [
            'id' => $id, 'version' => $version, 'json' => $json, 'nonce' => bin2hex($nonce), 'name' => bin2hex($name),
            'data' => base64_encode("\x01" . $nonce . sodium_crypto_aead_xchacha20poly1305_ietf_encrypt($plain, 'rjp-rec-v1' . $name . pack('N', $version), $nonce, $key(3))),
        ];
    }
    $device = substr(hash('sha256', 'device', true), 0, 16);
    $about = '{"name":"Télefoon 🌿","app":"android","seen":"2026-12-29"}';
    $deviceNonce = substr(hash('sha256', 'device nonce', true), 0, 24);
    $name = sodium_crypto_generichash("photo:$photoId", $key(4), 16);
    $nonce = substr(hash('sha256', 'photo nonce', true), 0, 24);
    return [
        'entropy' => bin2hex($entropy),
        'code' => implode(' ', $names),
        'link' => 'https://redjeplant.nl/sync#' . strtolower(implode('-', $names)),
        'root' => bin2hex($root),
        'garden_id' => bin2hex($key(1, 16)),
        'secret' => bin2hex($key(2)),
        'record_key' => bin2hex($key(3)),
        'name_key' => bin2hex($key(4)),
        'photo_key' => bin2hex($key(5)),
        'records' => $records,
        'device' => [
            'id' => bin2hex($device), 'json' => $about, 'nonce' => bin2hex($deviceNonce),
            'token' => 'rjp1.' . bin2hex($key(1, 16)) . '.' . bin2hex($key(2)) . '.' . bin2hex($device),
            'data' => base64_encode("\x01" . $deviceNonce . sodium_crypto_aead_xchacha20poly1305_ietf_encrypt(str_pad($about, 256, ' '), 'rjp-dev-v1' . $device, $deviceNonce, $key(3))),
        ],
        'photo' => [
            'id' => $photoId, 'jpeg' => base64_encode($jpeg), 'nonce' => bin2hex($nonce), 'name' => bin2hex($name),
            'data' => base64_encode("\x01" . $nonce . sodium_crypto_aead_xchacha20poly1305_ietf_encrypt($jpeg, 'rjp-pic-v1' . $name, $nonce, $key(5))),
        ],
    ];
}

/** Connecting with a QR code of the new device: $new and $old are the private keys of the device that shows it and of the one that scans. */
function pairing(array $plants, string $new, string $old, string $nonce, string $entropy): array
{
    $public = sodium_crypto_scalarmult_base($new);
    $once = sodium_crypto_scalarmult_base($old);
    $id = sodium_crypto_generichash('rjp-pair-v1' . $public, '', 16);
    $key = sodium_crypto_generichash('rjp-pair-v1' . $once . $public, sodium_crypto_scalarmult($old, $public), 32);
    $bits = sprintf('%08b%08b%08b', ...array_map('ord', str_split(substr(hash('sha256', $public, true), 0, 3))));
    return [
        'private_key' => bin2hex($new), 'public_key' => bin2hex($public),
        'link' => 'https://redjeplant.nl/sync#pair.' . sodium_bin2base64($public, SODIUM_BASE64_VARIANT_URLSAFE_NO_PADDING),
        'pair_id' => bin2hex($id), 'names' => [$plants[bindec(substr($bits, 0, 10))], $plants[bindec(substr($bits, 10, 10))]],
        'sender_private_key' => bin2hex($old), 'nonce' => bin2hex($nonce), 'entropy' => bin2hex($entropy),
        'data' => base64_encode("\x01" . $once . $nonce . sodium_crypto_aead_xchacha20poly1305_ietf_encrypt($entropy, 'rjp-pair-v1' . $id, $nonce, $key)),
    ];
}

$row = static fn (string $name, string $more = ''): string => '{"table":"plant","row":{"id":"019b0000-0000-7000-8000-000000000001","nickname":"' . $name . '"' . $more . '}}';
$exact = $row(str_repeat('x', 256 - strlen($row(''))));
$fixed = static fn (string $seed): string => substr(hash('sha256', $seed, true), 0, 14);
$jpeg = "\xff\xd8\xff" . str_repeat(hash('sha256', 'picture', true), 10);
$vectors = [
    vector($plants, $fixed('garden one'), [
        [1, '019b0000-0000-7000-8000-000000000001', $row('Gatenplant 🌿 é')],
        [70000, '019b0000-0000-7000-8000-000000000002', $exact],
    ], '019b0000-0000-7000-8000-0000000000aa', $jpeg),
    vector($plants, str_repeat("\0", 14), [], '019b0000-0000-7000-8000-0000000000aa', $jpeg),
    vector($plants, str_repeat("\xff", 14), [], '019b0000-0000-7000-8000-0000000000ab', $jpeg),
];
$names = explode(' ', $vectors[0]['code']);
$swapped = $names;
[$swapped[0], $swapped[1]] = [$swapped[1], $swapped[0]];
$other = $names;
$other[3] = 'Paddenstoel';
$longer = $names;
$longer[5] .= 'x';
$reading = [
    'accepted' => [
        implode(' ', $names), strtoupper(implode(' ', $names)), $vectors[0]['link'], implode("\n", $names),
        '  ' . implode(',  ', array_map(static fn (int $i, string $n) => ($i + 1) . '. ' . $n, array_keys($names), $names)) . ' ',
        implode(' ', array_map(static fn (string $n) => substr($n, 0, 4), $names)),
    ],
    'refused' => [
        ['text' => implode(' ', array_slice($names, 0, 11)), 'why' => 'count'],
        ['text' => implode(' ', [...$names, 'Acer']), 'why' => 'count'],
        ['text' => '', 'why' => 'count'],
        ['text' => implode(' ', $other), 'why' => 'unknown', 'word' => 'Paddenstoel'],
        ['text' => implode(' ', $longer), 'why' => 'unknown', 'word' => $longer[5]],
        ['text' => implode(' ', $swapped), 'why' => 'check'],
    ],
];
$seed = static fn (string $text): string => hash('sha256', $text, true);
$pairings = [
    pairing($plants, $seed('new device'), $seed('old device'), substr($seed('pair nonce'), 0, 24), $fixed('garden one')),
    pairing($plants, $seed('new device 2'), $seed('old device 2'), substr($seed('pair nonce 2'), 0, 24), str_repeat("\0", 14)),
];
echo json_encode(['vectors' => $vectors, 'reading' => $reading, 'pairing' => $pairings], JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE | JSON_THROW_ON_ERROR), "\n";
