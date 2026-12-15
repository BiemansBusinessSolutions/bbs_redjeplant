<?php
declare(strict_types=1);

/** Small JSON state files: read under a shared lock, written atomically (temp file + rename). */
final class JsonFile
{
    public static function read(string $path): ?array
    {
        $handle = @fopen($path, 'rb');
        if ($handle === false) {
            return null;
        }
        try {
            flock($handle, LOCK_SH);
            $data = stream_get_contents($handle);
        } finally {
            flock($handle, LOCK_UN);
            fclose($handle);
        }
        $value = json_decode((string) $data, true);
        return is_array($value) ? $value : null;
    }

    public static function write(string $path, array $value): void
    {
        $tmp = $path . '.tmp-' . bin2hex(random_bytes(4));
        if (file_put_contents($tmp, json_encode($value, JSON_UNESCAPED_SLASHES), LOCK_EX) === false) {
            throw new DeployError("cannot write $tmp", 500);
        }
        if (!rename($tmp, $path)) {
            @unlink($tmp);
            throw new DeployError("cannot replace $path", 500);
        }
    }
}
