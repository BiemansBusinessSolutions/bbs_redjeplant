<?php
// Untracked config files beside the releases: <site root>/.deploy/<name>.php, each returning an array. They hold
// the secrets of the server and never enter this repo; the *.example.php files beside src/ show their shape.
declare(strict_types=1);

final class Config
{
    /** The `.deploy` folder in the first ancestor of $from that has one. */
    public static function dir(string $from = __DIR__, int $maxLevels = 6): ?string
    {
        $dir = $from;
        for ($i = 0; $i <= $maxLevels; $i++) {
            if (@is_dir("$dir/.deploy")) {
                return "$dir/.deploy";
            }
            $parent = dirname($dir);
            if ($parent === $dir) {
                break;
            }
            $dir = $parent;
        }
        return null;
    }

    /**
     * The array in .deploy/<name>.php. Without that file the part of the site that needs it is not available.
     * @return array<string, mixed>
     */
    public static function load(string $name, ?string $dir = null): array
    {
        $dir ??= self::dir();
        $file = $dir === null ? '' : "$dir/$name.php";
        $config = $file !== '' && @is_file($file) ? (static fn (string $path): mixed => require $path)($file) : null;
        if (!is_array($config)) {
            throw new ApiError(503, 'not_configured');
        }
        return $config;
    }
}
