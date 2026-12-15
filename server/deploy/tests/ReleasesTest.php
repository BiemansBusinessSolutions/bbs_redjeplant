<?php
declare(strict_types=1);

function sha(string $c): string
{
    return str_repeat($c, 40);
}

function releasesRoot(): array
{
    if (!symlinksSupported()) {
        skip('symlinks unsupported here');
    }
    $root = tempDir();
    mkdir("$root/.deploy");
    return [$root, new Releases($root)];
}

function addRelease(string $root, Releases $r, string $sha, int $mtime): void
{
    $r->install($sha, function (string $dir) use ($sha): void {
        mkdir("$dir/public", 0755, true);
        file_put_contents("$dir/REVISION", $sha);
    });
    touch("$root/releases/$sha", $mtime);
}

test('releases: activate switches current', function () {
    [$root, $r] = releasesRoot();
    addRelease($root, $r, sha('a'), 100);
    assertSame(null, $r->current());
    $r->activate(sha('a'));
    assertSame(sha('a'), $r->current());
    assertSame(sha('a'), file_get_contents("$root/current/REVISION"));
});

test('releases: current is a relative link', function () {
    [$root, $r] = releasesRoot();
    addRelease($root, $r, sha('a'), 100);
    addRelease($root, $r, sha('b'), 200);
    $r->activate(sha('a'));
    $r->activate(sha('b'));
    assertSame('releases/' . sha('b'), readlink("$root/current"));
});

test('releases: activate records the previous release', function () {
    [$root, $r] = releasesRoot();
    addRelease($root, $r, sha('a'), 100);
    addRelease($root, $r, sha('b'), 200);
    $r->activate(sha('a'));
    $r->activate(sha('b'));
    assertSame(sha('a'), $r->previous());
});

test('releases: a leftover current.tmp is replaced', function () {
    [$root, $r] = releasesRoot();
    addRelease($root, $r, sha('a'), 100);
    symlink('releases/gone', "$root/current.tmp");
    $r->activate(sha('a'));
    assertSame(sha('a'), $r->current());
    assertTrue(!is_link("$root/current.tmp"));
});

test('releases: activating a missing release fails and keeps current', function () {
    [$root, $r] = releasesRoot();
    addRelease($root, $r, sha('a'), 100);
    $r->activate(sha('a'));
    assertThrows(fn () => $r->activate(sha('b')), 500);
    assertSame(sha('a'), $r->current());
});

test('releases: install cleans a stale tmp dir', function () {
    [$root, $r] = releasesRoot();
    mkdir("$root/releases/.tmp-" . sha('a'), 0755, true);
    file_put_contents("$root/releases/.tmp-" . sha('a') . '/junk', 'x');
    addRelease($root, $r, sha('a'), 100);
    assertTrue($r->has(sha('a')));
    assertTrue(!file_exists("$root/releases/" . sha('a') . '/junk'));
    assertTrue(!file_exists("$root/releases/.tmp-" . sha('a')));
});

test('releases: failed unpack leaves no release', function () {
    [$root, $r] = releasesRoot();
    try {
        $r->install(sha('a'), function (string $dir): void {
            mkdir($dir);
            throw new DeployError('boom', 400);
        });
    } catch (DeployError) {
    }
    assertTrue(!$r->has(sha('a')));
    assertTrue(!file_exists("$root/releases/.tmp-" . sha('a')));
});

test('releases: prune keeps newest five plus current and previous', function () {
    [$root, $r] = releasesRoot();
    foreach (str_split('01234567') as $i => $c) {
        addRelease($root, $r, sha($c), 1000 + $i);
    }
    $r->activate(sha('0')); // oldest becomes previous
    $r->activate(sha('1')); // second oldest is current
    $r->prune(5);
    $left = array_values(array_filter(scandir("$root/releases"), fn ($e) => $e[0] !== '.'));
    sort($left);
    assertSame(array_map('sha', str_split('0134567')), $left);
});

test('releases: invalid sha is refused', function () {
    [$root, $r] = releasesRoot();
    assertThrows(fn () => $r->activate('../../etc'), 400);
    assertThrows(fn () => $r->has('ABC'), 400);
});

test('releases: sha-256 commit ids (64 hex) are accepted', function () {
    [$root, $r] = releasesRoot();
    $long = str_repeat('ab', 32);
    addRelease($root, $r, $long, 100);
    $r->activate($long);
    assertSame($long, $r->current());
});

test('releases: lengths other than 40 or 64 are refused', function () {
    assertThrows(fn () => (new Releases(tempDir()))->has(str_repeat('a', 50)), 400);
});

test('releases: a sha with a trailing newline is refused', function () {
    assertThrows(fn () => (new Releases(tempDir()))->has(str_repeat('a', 40) . "\n"), 400);
});
