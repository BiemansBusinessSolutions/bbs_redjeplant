<?php
declare(strict_types=1);

const HOOK_SHA = 'abcdef0123456789abcdef0123456789abcdef01';

/** A docroot with .deploy/, a fixture release archive and a fake GitHub that serves it. */
function hookFixture(?string $revision = null, ?string $checksum = null): array
{
    $root = tempDir();
    mkdir("$root/.deploy");
    $archive = makeTarGz([['public/index.php', '<?php echo "hi";'], ['REVISION', $revision ?? HOOK_SHA]]);
    $sum = tempDir() . '/sum';
    file_put_contents($sum, ($checksum ?? hash_file('sha256', $archive)) . "  site.tar.gz\n");
    $base = 'https://github.com/' . TEST_REPO . '/releases/download/site-' . HOOK_SHA . '/site-' . HOOK_SHA . '.tar.gz';
    $calls = new ArrayObject();
    $download = function (string $url, string $dest) use ($archive, $sum, $base, $calls): void {
        $calls[] = $url;
        $source = match ($url) {
            $base => $archive,
            "$base.sha256" => $sum,
            default => throw new DeployError("unexpected url $url", 502),
        };
        copy($source, $dest);
    };
    $jwksCalls = [];
    $hook = new Hook(
        ['repo' => TEST_REPO, 'expect' => expectedClaims(), 'root' => $root, 'state' => "$root/.deploy"],
        new Jwks("$root/.deploy/jwks.json", countingFetch($jwksCalls, json_encode(['keys' => [makeKeyPair()['jwk']]]))),
        new ReplayGuard("$root/.deploy/jti.json"),
        new Releases($root),
        $download,
        fn () => TEST_NOW,
    );
    return [$hook, $root, $calls];
}

function bearer(array $claims = []): string
{
    return 'Bearer ' . token(array_merge(['sha' => HOOK_SHA], $claims));
}

test('hook: GET is refused with 405', function () {
    [$hook] = hookFixture();
    assertSame(405, $hook->handle('GET', bearer(), 0)['status']);
});

test('hook: missing or malformed bearer is 401', function () {
    [$hook] = hookFixture();
    assertSame(401, $hook->handle('POST', null, 0)['status']);
    assertSame(401, $hook->handle('POST', 'Basic abc', 0)['status']);
    assertSame(401, $hook->handle('POST', 'Bearer not.a.jwt', 0)['status']);
});

test('hook: a request body is refused', function () {
    [$hook] = hookFixture();
    assertSame(413, $hook->handle('POST', bearer(), 10)['status']);
});

test('hook: an oversized authorization header is refused', function () {
    [$hook] = hookFixture();
    assertSame(401, $hook->handle('POST', 'Bearer ' . str_repeat('a', 9000), 0)['status']);
});

test('hook: failure bodies carry no detail', function () {
    [$hook] = hookFixture();
    assertSame(['ok' => false], $hook->handle('POST', 'Bearer x.y.z', 0)['body']);
});

test('hook: valid token deploys and switches current', function () {
    [$hook, $root, $calls] = hookFixture();
    if (!symlinksSupported()) {
        skip('symlinks unsupported here');
    }
    $result = $hook->handle('POST', bearer(), 0);
    assertSame(['status' => 200, 'body' => ['ok' => true, 'live' => HOOK_SHA]], $result);
    assertSame(HOOK_SHA, (new Releases($root))->current());
    assertSame('<?php echo "hi";', file_get_contents("$root/current/public/index.php"));
    assertSame(2, count($calls));
    assertSame([], glob("$root/.deploy/download-*"));
});

test('hook: replayed token is refused', function () {
    [$hook] = hookFixture();
    if (!symlinksSupported()) {
        skip('symlinks unsupported here');
    }
    $token = bearer();
    assertSame(200, $hook->handle('POST', $token, 0)['status']);
    assertSame(401, $hook->handle('POST', $token, 0)['status']);
});

test('hook: new token for the live sha does not download again', function () {
    [$hook, $root, $calls] = hookFixture();
    if (!symlinksSupported()) {
        skip('symlinks unsupported here');
    }
    $hook->handle('POST', bearer(), 0);
    $result = $hook->handle('POST', bearer(), 0);
    assertSame(200, $result['status']);
    assertSame(2, count($calls));
});

test('hook: checksum mismatch is 502 and installs nothing', function () {
    [$hook, $root] = hookFixture(checksum: str_repeat('0', 64));
    assertSame(502, $hook->handle('POST', bearer(), 0)['status']);
    assertTrue(!is_dir("$root/releases/" . HOOK_SHA));
    assertSame(null, (new Releases($root))->current());
});

test('hook: archive whose REVISION differs from the token sha is refused', function () {
    [$hook, $root] = hookFixture(revision: str_repeat('9', 40));
    assertSame(400, $hook->handle('POST', bearer(), 0)['status']);
    assertTrue(!is_dir("$root/releases/" . HOOK_SHA));
});

test('hook: token without a valid sha is refused', function () {
    [$hook] = hookFixture();
    assertSame(400, $hook->handle('POST', bearer(['sha' => 'main']), 0)['status']);
});

test('hook: a held lock answers 409', function () {
    [$hook, $root] = hookFixture();
    $lock = fopen("$root/.deploy/lock", 'c');
    flock($lock, LOCK_EX);
    try {
        assertSame(409, $hook->handle('POST', bearer(), 0)['status']);
    } finally {
        flock($lock, LOCK_UN);
        fclose($lock);
    }
});

test('hook: failures are logged without the token', function () {
    [$hook, $root] = hookFixture();
    $token = bearer(['ref' => 'refs/heads/evil']);
    $hook->handle('POST', $token, 0);
    $log = (string) file_get_contents("$root/.deploy/log");
    assertTrue(str_contains($log, 'wrong ref'), 'log names the reason');
    assertTrue(!str_contains($log, substr($token, 7, 40)), 'log must not contain the token');
});

test('hook: a 64-hex sha passes the sha check', function () {
    [$hook] = hookFixture();
    // The fake GitHub only knows HOOK_SHA, so a valid 64-hex sha gets past the check and fails at download (502), not 400.
    assertSame(502, $hook->handle('POST', bearer(['sha' => str_repeat('cd', 32)]), 0)['status']);
});

test('hook: a bearer token with a trailing newline is refused', function () {
    [$hook] = hookFixture();
    assertSame(401, $hook->handle('POST', bearer() . "\n", 0)['status']);
});
