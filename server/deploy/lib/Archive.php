<?php
declare(strict_types=1);

/**
 * Unpacks a release archive (gzip-compressed ustar), accepting only what a release may contain:
 * regular files and folders under public/ or src/, plus the top-level REVISION file.
 *
 * Deliberately a small reader of its own, not PharData: links, PAX/GNU extension headers, odd
 * names and "..", which a general-purpose extractor might normalise or skip silently, are refused
 * outright. On any error the destination is removed again, so nothing half-written stays behind.
 */
final class Archive
{
    public const MAX_ENTRIES = 5000;
    public const MAX_BYTES = 100 * 1024 * 1024;

    private const NAME = '~^(?:(?:public|src)(?:/[A-Za-z0-9._-]+)*/?|REVISION)$~D';

    public static function extract(string $tarGz, string $destDir, int $maxBytes = self::MAX_BYTES): void
    {
        if (file_exists($destDir) || is_link($destDir)) {
            throw new DeployError("destination exists: $destDir", 500);
        }
        $in = @gzopen($tarGz, 'rb');
        if ($in === false) {
            throw new DeployError('cannot open archive', 400);
        }
        if (!mkdir($destDir, 0755)) {
            gzclose($in);
            throw new DeployError("cannot create $destDir", 500);
        }
        try {
            self::unpack($in, $destDir, $maxBytes);
        } catch (Throwable $e) {
            self::removeTree($destDir);
            throw $e instanceof DeployError ? $e : new DeployError('archive error: ' . $e->getMessage(), 400);
        } finally {
            gzclose($in);
        }
    }

    /** @param resource $in */
    private static function unpack($in, string $destDir, int $maxBytes): void
    {
        $entries = 0;
        $total = 0;
        while (true) {
            $header = self::readExactly($in, 512);
            if ($header === str_repeat("\0", 512)) {
                return; // end of archive (the second zero block is not needed)
            }
            if (++$entries > self::MAX_ENTRIES) {
                throw self::bad('too many entries');
            }
            [$name, $type, $size] = self::parseHeader($header);
            if ($type === '5') {
                if (!str_ends_with($name, '/') && $name !== 'public' && $name !== 'src') {
                    $name .= '/';
                }
                if ($name === 'REVISION/' || !preg_match(self::NAME, $name)) {
                    throw self::bad("refused name: $name");
                }
                self::ensureDir($destDir . '/' . rtrim($name, '/'));
                continue;
            }
            if (str_ends_with($name, '/') || !preg_match(self::NAME, $name) || in_array($name, ['public', 'src'], true)) {
                throw self::bad("refused name: $name");
            }
            $total += $size;
            if ($total > $maxBytes) {
                throw self::bad('archive too large');
            }
            $path = $destDir . '/' . $name;
            self::ensureDir(dirname($path));
            $out = fopen($path, 'xb');
            if ($out === false) {
                throw self::bad("duplicate or unwritable entry: $name");
            }
            try {
                $left = $size;
                while ($left > 0) {
                    $chunk = self::readExactly($in, min($left, 65536));
                    fwrite($out, $chunk);
                    $left -= strlen($chunk);
                }
            } finally {
                fclose($out);
            }
            $padding = (512 - $size % 512) % 512;
            if ($padding > 0) {
                self::readExactly($in, $padding);
            }
        }
    }

    /** @return array{0:string,1:string,2:int} name, type, size */
    private static function parseHeader(string $h): array
    {
        $stored = octdec(trim(substr($h, 148, 8), "\0 "));
        $unsigned = array_sum(array_map('ord', str_split(substr_replace($h, '        ', 148, 8))));
        if (!preg_match('/^[0-7]+$/D', trim(substr($h, 148, 8), "\0 ")) || $stored !== $unsigned) {
            throw self::bad('bad header checksum');
        }
        if (substr($h, 257, 6) !== "ustar\0" && substr($h, 257, 6) !== 'ustar ') {
            throw self::bad('not a ustar archive');
        }
        $type = $h[156];
        if ($type === "\0") {
            $type = '0';
        }
        if ($type !== '0' && $type !== '5') {
            throw self::bad('refused entry type ' . bin2hex($type));
        }
        $name = rtrim(substr($h, 0, 100), "\0");
        $prefix = rtrim(substr($h, 345, 155), "\0");
        if ($prefix !== '') {
            $name = "$prefix/$name";
        }
        foreach (explode('/', rtrim($name, '/')) as $segment) {
            if ($segment === '.' || $segment === '..') {
                throw self::bad("refused name: $name");
            }
        }
        $sizeField = trim(substr($h, 124, 12), "\0 ");
        if (!preg_match('/^[0-7]{1,11}$/D', $sizeField)) {
            throw self::bad('bad size field');
        }
        $size = (int) octdec($sizeField);
        if ($type === '5' && $size !== 0) {
            throw self::bad('directory with content');
        }
        return [$name, $type, $size];
    }

    /** @param resource $in */
    private static function readExactly($in, int $length): string
    {
        $data = '';
        while (strlen($data) < $length) {
            $chunk = gzread($in, $length - strlen($data));
            if ($chunk === false || $chunk === '') {
                throw self::bad('unexpected end of archive');
            }
            $data .= $chunk;
        }
        return $data;
    }

    private static function ensureDir(string $dir): void
    {
        if (!is_dir($dir) && !mkdir($dir, 0755, true) && !is_dir($dir)) {
            throw new DeployError("cannot create $dir", 500);
        }
    }

    private static function bad(string $reason): DeployError
    {
        return new DeployError("archive refused: $reason", 400);
    }

    public static function removeTree(string $path): void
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
                self::removeTree($path . '/' . $entry);
            }
        }
        @rmdir($path);
    }
}
