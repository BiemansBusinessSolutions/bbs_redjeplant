<?php
declare(strict_types=1);

/**
 * The release store in the document root:
 *   releases/<sha>/   unpacked releases
 *   current           relative symlink to releases/<sha>, replaced atomically
 *   .deploy/previous  the release that was live before the current one (kept for rollback)
 */
final class Releases
{
    public function __construct(private readonly string $root)
    {
    }

    public function current(): ?string
    {
        $target = @readlink($this->root . '/current');
        if ($target === false || !preg_match('~^releases/([0-9a-f]{40}(?:[0-9a-f]{24})?)$~D', $target, $m)) {
            return null;
        }
        return $m[1];
    }

    public function previous(): ?string
    {
        $value = trim((string) @file_get_contents($this->root . '/.deploy/previous'));
        return preg_match('/^[0-9a-f]{40}(?:[0-9a-f]{24})?$/D', $value) ? $value : null;
    }

    public function has(string $sha): bool
    {
        self::check($sha);
        return is_dir($this->root . "/releases/$sha");
    }

    /** @param callable(string $tmpDir): void $unpack must create $tmpDir and fill it */
    public function install(string $sha, callable $unpack): void
    {
        self::check($sha);
        $releases = $this->root . '/releases';
        if (!is_dir($releases) && !mkdir($releases, 0755, true) && !is_dir($releases)) {
            throw new DeployError('cannot create releases dir', 500);
        }
        $tmp = "$releases/.tmp-$sha";
        Archive::removeTree($tmp);
        try {
            $unpack($tmp);
            if (!rename($tmp, "$releases/$sha")) {
                throw new DeployError("cannot move release $sha into place", 500);
            }
        } finally {
            Archive::removeTree($tmp);
        }
    }

    public function activate(string $sha): void
    {
        if (!$this->has($sha)) {
            throw new DeployError("release $sha is not installed", 500);
        }
        $before = $this->current();
        $link = $this->root . '/current';
        $tmp = $this->root . '/current.tmp';
        @unlink($tmp);
        if (!symlink("releases/$sha", $tmp) || !rename($tmp, $link)) {
            @unlink($tmp);
            throw new DeployError("cannot switch to $sha", 500);
        }
        if ($before !== null && $before !== $sha) {
            file_put_contents($this->root . '/.deploy/previous', $before . "\n", LOCK_EX);
        }
    }

    /** Removes all but the newest $keep releases; the current and previous ones always stay. */
    public function prune(int $keep = 5): void
    {
        $dir = $this->root . '/releases';
        $all = [];
        foreach (scandir($dir) ?: [] as $entry) {
            if (preg_match('/^[0-9a-f]{40}(?:[0-9a-f]{24})?$/D', $entry) && is_dir("$dir/$entry")) {
                $all[$entry] = filemtime("$dir/$entry");
            }
        }
        arsort($all);
        $protected = array_filter([$this->current(), $this->previous()]);
        foreach (array_slice(array_keys($all), $keep) as $sha) {
            if (!in_array($sha, $protected, true)) {
                Archive::removeTree("$dir/$sha");
            }
        }
    }

    private static function check(string $sha): void
    {
        if (!preg_match('/^[0-9a-f]{40}(?:[0-9a-f]{24})?$/D', $sha)) {
            throw new DeployError('invalid revision', 400);
        }
    }
}
