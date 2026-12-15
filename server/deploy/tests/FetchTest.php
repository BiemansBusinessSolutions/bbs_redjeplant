<?php
declare(strict_types=1);

foreach ([
    'https://github.com/BiemansBusinessSolutions/bbs_redjeplant/releases/download/x/y' => true,
    'https://objects.githubusercontent.com/github-production-release-asset/1' => true,
    'https://release-assets.githubusercontent.com/github-production-release-asset/1' => true,
    'https://token.actions.githubusercontent.com/.well-known/jwks' => true,
    'http://github.com/x' => false,
    'https://evil.com/x' => false,
    'https://github.com.evil.com/x' => false,
    'https://evilgithubusercontent.com/x' => false,
    'https://github.com@evil.com/x' => false,
    'https://user:pw@github.com/x' => false,
    'https://github.com:8443/x' => false,
    'ftp://github.com/x' => false,
    '/relative' => false,
    '' => false,
] as $url => $allowed) {
    test('fetch: host check ' . ($allowed ? 'allows ' : 'refuses ') . ($url === '' ? '(empty)' : $url), function () use ($url, $allowed) {
        assertSame($allowed, Fetch::isAllowedUrl($url));
    });
}

test('fetch: checksum matches', function () {
    $dir = tempDir();
    file_put_contents("$dir/a", 'hello');
    file_put_contents("$dir/a.sha256", hash('sha256', 'hello') . "  site-x.tar.gz\n");
    Fetch::checkSha256("$dir/a", "$dir/a.sha256");
    assertTrue(true);
});

test('fetch: checksum mismatch is a 502', function () {
    $dir = tempDir();
    file_put_contents("$dir/a", 'hello');
    file_put_contents("$dir/a.sha256", hash('sha256', 'other') . "  site-x.tar.gz\n");
    assertThrows(fn () => Fetch::checkSha256("$dir/a", "$dir/a.sha256"), 502);
});

test('fetch: malformed checksum file is a 502', function () {
    $dir = tempDir();
    file_put_contents("$dir/a", 'hello');
    file_put_contents("$dir/a.sha256", "nothex  x\n");
    assertThrows(fn () => Fetch::checkSha256("$dir/a", "$dir/a.sha256"), 502);
});

test('fetch: redirect target is resolved and checked', function () {
    assertSame('https://github.com/a/b', Fetch::resolveLocation('https://github.com/x/y', '/a/b'));
    assertSame('https://objects.githubusercontent.com/z', Fetch::resolveLocation('https://github.com/x', 'https://objects.githubusercontent.com/z'));
    assertSame(null, Fetch::resolveLocation('https://github.com/x', '//evil.com/z'));
    assertSame(null, Fetch::resolveLocation('https://github.com/x', 'https://evil.com/z'));
});
