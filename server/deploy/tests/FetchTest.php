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


test('fetch: redirect target is resolved and checked', function () {
    assertSame('https://github.com/a/b', Fetch::resolveLocation('https://github.com/x/y', '/a/b'));
    assertSame('https://objects.githubusercontent.com/z', Fetch::resolveLocation('https://github.com/x', 'https://objects.githubusercontent.com/z'));
    assertSame(null, Fetch::resolveLocation('https://github.com/x', '//evil.com/z'));
    assertSame(null, Fetch::resolveLocation('https://github.com/x', 'https://evil.com/z'));
});

test('fetch: curl accepts every option on this platform (old libcurl included)', function () {
    $curl = curl_init();
    $options = Fetch::curlOptions(fn ($ch, string $line): int => strlen($line), fn ($ch, string $data): int => strlen($data));
    assertTrue(curl_setopt_array($curl, $options), 'curl_setopt_array refused an option');
});
