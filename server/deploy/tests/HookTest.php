<?php
declare(strict_types=1);

const HOOK_SHA = 'abcdef0123456789abcdef0123456789abcdef01';

/** A docroot with .deploy/, a fixture release archive and a fake GitHub that serves it. */
function hookFixture(?string $revision = null): array
{
    $root = tempDir();
    mkdir("$root/.deploy");
    $archive = makeTarGz([['public/index.php', '<?php echo "hi";'], ['REVISION', $revision ?? HOOK_SHA]]);
    $base = 'https://github.com/' . TEST_REPO . '/releases/download/site-' . HOOK_SHA . '/site-' . HOOK_SHA . '.tar.gz';
    $calls = new ArrayObject();
    $download = function (string $url, string $dest) use ($archive, $base, $calls): void {
        $calls[] = $url;
        if ($url !== $base) {
            throw new DeployError("unexpected url $url", 502);
        }
        copy($archive, $dest);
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
    $GLOBALS['hookDigest'] = hash_file('sha256', $archive);
    return [$hook, $root, $calls];
}

/** The request body the workflow sends: the digest of the archive it built. */
function digestBody(?string $digest = null): string
{
    return json_encode(['sha256' => $digest ?? $GLOBALS['hookDigest']]);
}

function bearer(array $claims = []): string
{
    return 'Bearer ' . token(array_merge(['sha' => HOOK_SHA], $claims));
}

test('hook: GET is refused with 405', function () {
    [$hook] = hookFixture();
    assertSame(405, $hook->handle('GET', bearer(), digestBody())['status']);
});

test('hook: missing or malformed bearer is 401', function () {
    [$hook] = hookFixture();
    assertSame(401, $hook->handle('POST', null, digestBody())['status']);
    assertSame(401, $hook->handle('POST', 'Basic abc', digestBody())['status']);
    assertSame(401, $hook->handle('POST', 'Bearer not.a.jwt', digestBody())['status']);
});

test('hook: an oversized body is refused', function () {
    [$hook] = hookFixture();
    assertSame(413, $hook->handle('POST', bearer(), str_repeat(' ', 300))['status']);
});

test('hook: a body without a valid digest is refused', function () {
    [$hook, $root, $calls] = hookFixture();
    assertSame(400, $hook->handle('POST', bearer(), '')['status']);
    assertSame(400, $hook->handle('POST', bearer(), '{"sha256":"xyz"}')['status']);
    assertSame(400, $hook->handle('POST', bearer(), '{"sha256":"' . str_repeat('A', 64) . '"}')['status']);
    assertSame(0, count($calls));
});

test('hook: the digest is checked only after the token', function () {
    [$hook] = hookFixture();
    assertSame(401, $hook->handle('POST', 'Bearer x.y.z', '')['status']);
});

test('hook: an oversized authorization header is refused', function () {
    [$hook] = hookFixture();
    assertSame(401, $hook->handle('POST', 'Bearer ' . str_repeat('a', 9000), digestBody())['status']);
});

test('hook: failure bodies carry no detail', function () {
    [$hook] = hookFixture();
    assertSame(['ok' => false], $hook->handle('POST', 'Bearer x.y.z', digestBody())['body']);
});

test('hook: valid token deploys and switches current', function () {
    [$hook, $root, $calls] = hookFixture();
    if (!symlinksSupported()) {
        skip('symlinks unsupported here');
    }
    $result = $hook->handle('POST', bearer(), digestBody());
    assertSame(['status' => 200, 'body' => ['ok' => true, 'live' => HOOK_SHA]], $result);
    assertSame(HOOK_SHA, (new Releases($root))->current());
    assertSame('<?php echo "hi";', file_get_contents("$root/current/public/index.php"));
    assertSame(1, count($calls));
    assertSame([], glob("$root/.deploy/download-*"));
});

test('hook: replayed token is refused', function () {
    [$hook] = hookFixture();
    if (!symlinksSupported()) {
        skip('symlinks unsupported here');
    }
    $token = bearer();
    assertSame(200, $hook->handle('POST', $token, digestBody())['status']);
    assertSame(401, $hook->handle('POST', $token, digestBody())['status']);
});

test('hook: new token for the live sha does not download again', function () {
    [$hook, $root, $calls] = hookFixture();
    if (!symlinksSupported()) {
        skip('symlinks unsupported here');
    }
    $hook->handle('POST', bearer(), digestBody());
    $result = $hook->handle('POST', bearer(), digestBody());
    assertSame(200, $result['status']);
    assertSame(1, count($calls));
});

test('hook: archive not matching the digest is 502 and installs nothing', function () {
    [$hook, $root] = hookFixture();
    assertSame(502, $hook->handle('POST', bearer(), digestBody(str_repeat('0', 64)))['status']);
    assertTrue(!is_dir("$root/releases/" . HOOK_SHA));
    assertSame(null, (new Releases($root))->current());
});

test('hook: archive whose REVISION differs from the token sha is refused', function () {
    [$hook, $root] = hookFixture(revision: str_repeat('9', 40));
    assertSame(400, $hook->handle('POST', bearer(), digestBody())['status']);
    assertTrue(!is_dir("$root/releases/" . HOOK_SHA));
});

test('hook: token without a valid sha is refused', function () {
    [$hook] = hookFixture();
    assertSame(400, $hook->handle('POST', bearer(['sha' => 'main']), digestBody())['status']);
});

test('hook: a held lock answers 409', function () {
    [$hook, $root] = hookFixture();
    $lock = fopen("$root/.deploy/lock", 'c');
    flock($lock, LOCK_EX);
    try {
        assertSame(409, $hook->handle('POST', bearer(), digestBody())['status']);
    } finally {
        flock($lock, LOCK_UN);
        fclose($lock);
    }
});

test('hook: failures are logged without the token', function () {
    [$hook, $root] = hookFixture();
    $token = bearer(['ref' => 'refs/heads/evil']);
    $hook->handle('POST', $token, digestBody());
    $log = (string) file_get_contents("$root/.deploy/log");
    assertTrue(str_contains($log, 'wrong ref'), 'log names the reason');
    assertTrue(!str_contains($log, substr($token, 7, 40)), 'log must not contain the token');
});

test('hook: a 64-hex sha passes the sha check', function () {
    [$hook] = hookFixture();
    // The fake GitHub only knows HOOK_SHA, so a valid 64-hex sha gets past the check and fails at download (502), not 400.
    assertSame(502, $hook->handle('POST', bearer(['sha' => str_repeat('cd', 32)]), digestBody())['status']);
});

test('hook: a bearer token with a trailing newline is refused', function () {
    [$hook] = hookFixture();
    assertSame(401, $hook->handle('POST', bearer() . "\n", digestBody())['status']);
});
