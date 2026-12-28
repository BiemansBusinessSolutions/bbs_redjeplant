<?php
declare(strict_types=1);

const API_PORT = 8791;

/** Two plants: the first has two photos, of which one is a gallery photo. */
const GALLERY = [
    'photos' => [
        '11111111-1111-5111-8111-111111111111' => 'aaaaaaaa-aaaa-5aaa-8aaa-aaaaaaaaaaaa',
        '22222222-2222-5222-8222-222222222222' => 'aaaaaaaa-aaaa-5aaa-8aaa-aaaaaaaaaaaa',
        '33333333-3333-5333-8333-333333333333' => 'bbbbbbbb-bbbb-5bbb-8bbb-bbbbbbbbbbbb',
    ],
    'files' => ['inat-22-l.jpg'],
];

/** The test database, straight, to look into it and to set the clock of a row back. */
function db(): PDO
{
    static $db = null;
    return $db ??= Database::open([
        'dsn' => getenv('RJP_DB_DSN') ?: 'mysql:host=127.0.0.1;dbname=rjp_test;charset=utf8mb4',
        'user' => getenv('RJP_DB_USER') ?: 'rjp',
        'password' => getenv('RJP_DB_PASSWORD') ?: 'rjp',
    ]);
}

function startApi(): void
{
    $db = db();
    $db->exec('SET FOREIGN_KEY_CHECKS = 0');
    foreach ($db->query('SHOW TABLES')->fetchAll(PDO::FETCH_COLUMN) as $table) {
        $db->exec("DROP TABLE `$table`");
    }
    $db->exec('SET FOREIGN_KEY_CHECKS = 1');
    $root = tempDir();
    putenv("RJP_API_ROOT=$root");
    Photos::$root = "$root/.deploy/photos";
    file_put_contents("$root/gallery.json", json_encode(GALLERY));
    putenv("RJP_GALLERY=$root/gallery.json");
    // exec: the process that ends is then the server itself.
    $process = proc_open(['bash', __DIR__ . '/../../tools/dev-api.sh', (string) API_PORT], [2 => ['file', "$root/api.log", 'w']], $pipes);
    register_shutdown_function(static function () use ($process): void {
        $pid = proc_get_status($process)['pid'];
        exec("pkill -TERM -P $pid");
        proc_terminate($process);
    });
    for ($i = 0; $i < 50; $i++) {
        if (@fsockopen('127.0.0.1', API_PORT) !== false) {
            // The first request after a deploy makes the tables.
            assertSame(401, call('GET', '/v1/sync/garden', newToken())[0]);
            return;
        }
        usleep(100_000);
    }
    throw new RuntimeException('the API did not start: ' . @file_get_contents("$root/api.log"));
}

/** @return array{0: int, 1: mixed} status and body; JSON is decoded */
function call(string $method, string $path, ?string $token = null, mixed $body = null, array $headers = []): array
{
    $curl = curl_init('http://127.0.0.1:' . API_PORT . $path);
    if ($token !== null) {
        $headers[] = "Authorization: Bearer $token";
    }
    curl_setopt_array($curl, [CURLOPT_CUSTOMREQUEST => $method, CURLOPT_RETURNTRANSFER => true, CURLOPT_HTTPHEADER => $headers, CURLOPT_PROXY => '']);
    if ($body !== null) {
        curl_setopt($curl, CURLOPT_POSTFIELDS, is_string($body) ? $body : json_encode($body));
    }
    $answer = curl_exec($curl);
    $json = str_starts_with((string) curl_getinfo($curl, CURLINFO_CONTENT_TYPE), 'application/json');
    return [curl_getinfo($curl, CURLINFO_RESPONSE_CODE), $json ? json_decode((string) $answer, true) : $answer];
}

function newToken(): string
{
    return 'rjp1.' . bin2hex(random_bytes(16)) . '.' . bin2hex(random_bytes(32));
}

/** A garden with a subscription until $until. @return array{token: string, epoch: string, ref: string, id: string} */
function garden(string $until = '+30 days', bool $renews = true): array
{
    db()->exec('DELETE FROM rate_limit');
    $token = newToken();
    [$status, $body] = call('PUT', '/v1/sync/garden', $token);
    assertSame(200, $status);
    assertTrue(Subscriptions::set(db(), $body['billing_ref'], 'gift', $body['billing_ref'], new DateTimeImmutable($until), $renews));
    return ['token' => $token, 'epoch' => $body['epoch'], 'ref' => $body['billing_ref'], 'id' => (string) hex2bin(explode('.', $token)[1])];
}

/** The same garden from another device. @return array{token: string, epoch: string, ref: string, id: string, device: string} */
function device(array $g): array
{
    $device = bin2hex(random_bytes(16));
    return ['token' => "$g[token].$device", 'device' => $device] + $g;
}

function push(array $g, array $records): array
{
    return call('POST', '/v1/sync/records', $g['token'], ['epoch' => $g['epoch'], 'records' => $records]);
}

function pull(array $g, int $since = 0): array
{
    return call('GET', "/v1/sync/records?since=$since&epoch=$g[epoch]", $g['token']);
}

function cipher(int $size = 100): string
{
    return base64_encode(random_bytes($size));
}
