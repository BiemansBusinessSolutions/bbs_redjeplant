<?php
// Minimal test harness for the deploy hook: no Composer, so CI and shared hosting need nothing extra.
declare(strict_types=1);

require_once __DIR__ . '/../lib/DeployError.php';
foreach (glob(__DIR__ . '/../lib/*.php') as $file) {
    require_once $file;
}

final class SkipTest extends Exception {}

$GLOBALS['__tests'] = [];

function test(string $name, callable $fn): void
{
    $GLOBALS['__tests'][] = [$name, $fn];
}

function skip(string $reason): never
{
    throw new SkipTest($reason);
}

function assertSame(mixed $expected, mixed $actual, string $message = ''): void
{
    if ($expected !== $actual) {
        throw new AssertionError(sprintf(
            "%sexpected %s, got %s",
            $message === '' ? '' : "$message: ",
            var_export($expected, true),
            var_export($actual, true)
        ));
    }
}

function assertTrue(bool $condition, string $message = 'expected true'): void
{
    if (!$condition) {
        throw new AssertionError($message);
    }
}

function assertThrows(callable $fn, int $code): void
{
    try {
        $fn();
    } catch (DeployError $e) {
        assertSame($code, $e->getCode(), 'DeployError code (' . $e->getMessage() . ')');
        return;
    }
    throw new AssertionError("expected DeployError($code), nothing thrown");
}

function b64url(string $data): string
{
    return rtrim(strtr(base64_encode($data), '+/', '-_'), '=');
}

/** @return array{private: OpenSSLAsymmetricKey, jwk: array} */
function makeKeyPair(string $kid = 'test-kid'): array
{
    static $cache = [];
    if (isset($cache[$kid])) {
        return $cache[$kid];
    }
    $key = openssl_pkey_new(['private_key_bits' => 2048, 'private_key_type' => OPENSSL_KEYTYPE_RSA]);
    if ($key === false) {
        throw new RuntimeException('openssl_pkey_new failed: ' . openssl_error_string());
    }
    $details = openssl_pkey_get_details($key);
    $jwk = [
        'kty' => 'RSA',
        'alg' => 'RS256',
        'use' => 'sig',
        'kid' => $kid,
        'n' => b64url($details['rsa']['n']),
        'e' => b64url($details['rsa']['e']),
    ];
    return $cache[$kid] = ['private' => $key, 'jwk' => $jwk];
}

function signJwt(array $header, array $claims, OpenSSLAsymmetricKey $privateKey): string
{
    $input = b64url(json_encode($header)) . '.' . b64url(json_encode($claims));
    openssl_sign($input, $signature, $privateKey, OPENSSL_ALGO_SHA256);
    return $input . '.' . b64url($signature);
}

function tempDir(): string
{
    $dir = sys_get_temp_dir() . DIRECTORY_SEPARATOR . 'rjp-test-' . bin2hex(random_bytes(6));
    mkdir($dir, 0700, true);
    register_shutdown_function(static fn () => removeTree($dir));
    return $dir;
}

function removeTree(string $path): void
{
    if (is_link($path) || is_file($path)) {
        @unlink($path);
        return;
    }
    if (!is_dir($path)) {
        return;
    }
    foreach (scandir($path) as $entry) {
        if ($entry !== '.' && $entry !== '..') {
            removeTree($path . DIRECTORY_SEPARATOR . $entry);
        }
    }
    @rmdir($path);
}

function symlinksSupported(): bool
{
    static $supported = null;
    if ($supported === null) {
        $dir = tempDir();
        mkdir("$dir/target");
        $supported = @symlink('target', "$dir/link") && is_link("$dir/link");
    }
    return $supported;
}

const TEST_REPO = 'BiemansBusinessSolutions/bbs_redjeplant';
const TEST_NOW = 1_800_000_000;

/** The claims a genuine deploy token carries. */
function goodClaims(array $override = []): array
{
    return array_merge([
        'iss' => 'https://token.actions.githubusercontent.com',
        'aud' => 'https://redjeplant.nl/deploy-hook',
        'repository' => TEST_REPO,
        'repository_id' => '1497529178',
        'repository_owner_id' => '357841332',
        'ref' => 'refs/heads/main',
        'environment' => 'production',
        'job_workflow_ref' => TEST_REPO . '/.github/workflows/deploy.yml@refs/heads/main',
        'event_name' => 'push',
        'sha' => str_repeat('a1', 20),
        'jti' => bin2hex(random_bytes(8)),
        'iat' => TEST_NOW - 10,
        'nbf' => TEST_NOW - 10,
        'exp' => TEST_NOW + 290,
    ], $override);
}

function expectedClaims(): array
{
    return [
        'iss' => 'https://token.actions.githubusercontent.com',
        'aud' => 'https://redjeplant.nl/deploy-hook',
        'repository_id' => '1497529178',
        'repository_owner_id' => '357841332',
        'ref' => 'refs/heads/main',
        'environment' => 'production',
        'job_workflow_ref' => TEST_REPO . '/.github/workflows/deploy.yml@refs/heads/main',
        'event_names' => ['push', 'workflow_dispatch'],
    ];
}
