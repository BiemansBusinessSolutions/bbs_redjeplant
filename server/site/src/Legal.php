<?php
// The company's legal details for the About screens of the mobile apps (charter §3.5). They live in an
// untracked config file beside the releases (<site root>/.deploy/legal.php) and never in this repo.
declare(strict_types=1);

final class Legal
{
    /** Bytes, not characters: mbstring is not guaranteed on the host. */
    private const MAX_BYTES = 400;
    private const OPTIONAL = ['kvk', 'vat', 'email'];

    /** The config file: `.deploy/legal.php` in the first ancestor of $from that has a `.deploy` folder. */
    public static function findConfig(string $from, int $maxLevels = 6): ?string
    {
        $dir = $from;
        for ($i = 0; $i <= $maxLevels; $i++) {
            if (@is_dir("$dir/.deploy")) {
                $file = "$dir/.deploy/legal.php";
                return @is_file($file) ? $file : null;
            }
            $parent = dirname($dir);
            if ($parent === $dir) {
                break;
            }
            $dir = $parent;
        }
        return null;
    }

    /** The config array, or null when it is missing or does not load. Errors are never shown. */
    public static function load(?string $file): ?array
    {
        if ($file === null) {
            return null;
        }
        try {
            $config = (static fn (string $path): mixed => require $path)($file);
        } catch (Throwable) {
            return null;
        }
        return is_array($config) ? $config : null;
    }

    /**
     * Only known keys pass, as trimmed strings; an address in the config is never served. A missing or invalid config gives 503.
     * @return array{status: int, body: array<string, mixed>}
     */
    public static function response(?array $config): array
    {
        $unavailable = ['status' => 503, 'body' => ['available' => false]];
        if ($config === null) {
            return $unavailable;
        }
        $name = self::text($config['name'] ?? null);
        if ($name === null) {
            return $unavailable;
        }
        $body = ['available' => true, 'name' => $name];
        foreach (self::OPTIONAL as $key) {
            $value = $config[$key] ?? null;
            if ($value === null) {
                continue;
            }
            $text = self::text($value);
            if ($text === null) {
                return $unavailable;
            }
            $body[$key] = $text;
        }
        return ['status' => 200, 'body' => $body];
    }

    private static function text(mixed $value): ?string
    {
        if (!is_string($value)) {
            return null;
        }
        $text = trim($value);
        // Valid UTF-8 (so json_encode cannot fail), no control characters, not empty, not huge.
        if ($text === '' || strlen($text) > self::MAX_BYTES || preg_match('/^[^\x00-\x1F\x7F]*$/u', $text) !== 1) {
            return null;
        }
        return $text;
    }
}
