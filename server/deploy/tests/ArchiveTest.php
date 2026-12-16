<?php
declare(strict_types=1);

/** One ustar header block; $type '0' file, '5' dir, '1' hard link, '2' symlink. */
function tarHeader(string $name, string $type, int $size, string $link = ''): string
{
    $prefix = '';
    if (strlen($name) > 100) {
        $cut = strrpos(substr($name, 0, 156), '/');
        $prefix = substr($name, 0, $cut);
        $name = substr($name, $cut + 1);
    }
    $h = str_pad($name, 100, "\0")
        . str_pad(sprintf('%07o', $type === '5' ? 0755 : 0644), 8, "\0")
        . str_pad('0000000', 8, "\0") . str_pad('0000000', 8, "\0")
        . str_pad(sprintf('%011o', $size), 12, "\0")
        . str_pad(sprintf('%011o', 0), 12, "\0")
        . '        '
        . $type
        . str_pad($link, 100, "\0")
        . "ustar\0" . '00'
        . str_pad('', 32, "\0") . str_pad('', 32, "\0")
        . str_pad('', 8, "\0") . str_pad('', 8, "\0")
        . str_pad($prefix, 155, "\0");
    $h = str_pad($h, 512, "\0");
    $sum = array_sum(array_map('ord', str_split($h)));
    return substr_replace($h, sprintf("%06o\0 ", $sum), 148, 8);
}

/** @param list<array{0:string,1?:string,2?:string,3?:string}> $entries [name, content, type, link] */
function makeTarGz(array $entries): string
{
    $tar = '';
    foreach ($entries as $e) {
        [$name, $content, $type, $link] = $e + [1 => '', 2 => null, 3 => ''];
        $type ??= str_ends_with($name, '/') ? '5' : '0';
        $size = $type === '0' ? strlen($content) : 0;
        $tar .= tarHeader($name, $type, $size, $link);
        if ($size > 0) {
            $tar .= str_pad($content, (int) ceil($size / 512) * 512, "\0");
        }
    }
    $tar .= str_repeat("\0", 1024);
    $file = tempDir() . '/a.tar.gz';
    file_put_contents($file, gzencode($tar, 6));
    return $file;
}

function validEntries(): array
{
    return [['public/'], ['public/index.php', '<?php echo 1;'], ['src/'], ['src/a.php', '<?php'], ['REVISION', str_repeat('a', 40)]];
}

test('archive: reference photos and the plant database unpack (scripts/build-site.sh layout)', function () {
    $dest = tempDir() . '/out';
    $webp = "RIFF\x10\0\0\0WEBPVP8 binary\0\xff";
    Archive::extract(makeTarGz(array_merge(validEntries(), [
        ['public/data/'], ['public/data/plant-images/'],
        ['public/data/plant-images/inat-135050254-d.webp', $webp],
        ['public/data/plant-images/inat-135050254-t.webp', $webp],
        ['public/data/plant-db/'], ['public/data/plant-db/' . str_repeat('ab', 48) . '.db', 'SQLite format 3'],
    ])), $dest);
    assertSame($webp, file_get_contents("$dest/public/data/plant-images/inat-135050254-t.webp"));
});

test('archive: valid archive unpacks', function () {
    $dest = tempDir() . '/out';
    Archive::extract(makeTarGz(validEntries()), $dest);
    assertSame('<?php echo 1;', file_get_contents("$dest/public/index.php"));
    assertSame(str_repeat('a', 40), file_get_contents("$dest/REVISION"));
});

test('archive: files without explicit dir entries unpack', function () {
    $dest = tempDir() . '/out';
    Archive::extract(makeTarGz([['public/css/app.1a2b3c4d.css', 'body{}']]), $dest);
    assertSame('body{}', file_get_contents("$dest/public/css/app.1a2b3c4d.css"));
});

test('archive: long ustar names via prefix unpack', function () {
    $name = 'public/' . str_repeat('d/', 60) . 'f.js';
    $dest = tempDir() . '/out';
    Archive::extract(makeTarGz([[$name, 'x']]), $dest);
    assertSame('x', file_get_contents("$dest/$name"));
});

test('archive: destination must not exist', function () {
    $dest = tempDir();
    assertThrows(fn () => Archive::extract(makeTarGz(validEntries()), $dest), 500);
});

foreach ([
    'parent segment' => [['public/../../x', 'evil']],
    'parent at start' => [['../x', 'evil']],
    'absolute path' => [['/etc/x', 'evil']],
    'outside public|src' => [['other/x', 'evil']],
    'space in name' => [['public/a b', 'x']],
    'dot segment' => [['public/./x', 'x']],
    'empty segment' => [['public//x', 'x']],
    'backslash' => [['public\\x', 'x']],
    'symlink' => [['public/link', '', '2', '/etc/passwd']],
    'hard link' => [['public/link', '', '1', 'public/index.php']],
    'gnu long name' => [['././@LongLink', 'public/x', 'L']],
    'pax header' => [['PaxHeader/x', 'path=public/x', 'x']],
    'revision as dir' => [['REVISION/']],
] as $label => $bad) {
    test("archive: rejects $label and writes nothing", function () use ($bad) {
        $dest = tempDir() . '/out';
        $entries = array_merge([['public/ok.php', 'ok']], $bad);
        assertThrows(fn () => Archive::extract(makeTarGz($entries), $dest), 400);
        assertTrue(!file_exists($dest), 'destination must be removed');
    });
}

test('archive: rejects more than 5000 entries', function () {
    $entries = [];
    for ($i = 0; $i <= 5000; $i++) {
        $entries[] = ["public/f$i"];
    }
    $dest = tempDir() . '/out';
    assertThrows(fn () => Archive::extract(makeTarGz($entries), $dest), 400);
    assertTrue(!file_exists($dest));
});

test('archive: rejects an unpacked size over the limit', function () {
    $dest = tempDir() . '/out';
    $file = makeTarGz([['public/big', str_repeat('x', 2048)]]);
    assertThrows(fn () => Archive::extract($file, $dest, maxBytes: 1024), 400);
    assertTrue(!file_exists($dest));
});

test('archive: rejects a bad header checksum', function () {
    $file = makeTarGz(validEntries());
    $tar = gzdecode(file_get_contents($file));
    $tar[0] = 'q';
    file_put_contents($file, gzencode($tar));
    $dest = tempDir() . '/out';
    assertThrows(fn () => Archive::extract($file, $dest), 400);
});

test('archive: rejects a truncated archive', function () {
    $file = makeTarGz(validEntries());
    $tar = gzdecode(file_get_contents($file));
    file_put_contents($file, gzencode(substr($tar, 0, 700)));
    $dest = tempDir() . '/out';
    assertThrows(fn () => Archive::extract($file, $dest), 400);
    assertTrue(!file_exists($dest));
});

test('archive: rejects a non-gzip file', function () {
    $file = tempDir() . '/x.tar.gz';
    file_put_contents($file, 'not gzip at all');
    assertThrows(fn () => Archive::extract($file, tempDir() . '/out'), 400);
});

test('archive: rejects a name with a trailing newline', function () {
    $dest = tempDir() . '/out';
    assertThrows(fn () => Archive::extract(makeTarGz([["public/x\n", 'x']]), $dest), 400);
    assertTrue(!file_exists($dest));
});
