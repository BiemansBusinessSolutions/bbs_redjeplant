<?php
// The encrypted photos of a garden: one file each, in a folder that is not on the web. The names are ids that say
// nothing, and the server cannot read what is in them.
declare(strict_types=1);

final class Photos
{
    /** A photo is at most 2 MiB (shared/user-db/EXPORT.md); encryption adds 41 bytes. */
    public const MAX_SIZE = 2 * 1024 * 1024 + 41;
    /** All photos of one garden: 1 GiB is about 5000. */
    public const MAX_TOTAL = 1024 * 1024 * 1024;

    /** Where the files are; tests set another folder. */
    public static ?string $root = null;

    public static function put(PDO $db, array $garden, string $id, string $data): void
    {
        $size = strlen($data);
        if ($size < 42 || $size > self::MAX_SIZE) {
            throw new ApiError(400, 'bad_request');
        }
        Database::transaction($db, static function () use ($db, $garden, $id, $data, $size): void {
            $lock = $db->prepare('SELECT photo_bytes FROM garden WHERE id = ? FOR UPDATE');
            $lock->execute([$garden['id']]);
            $total = $lock->fetchColumn();
            if ($total === false) {
                throw new ApiError(401, 'unknown_garden');
            }
            $total = (int) $total - self::size($db, $garden['id'], $id) + $size;
            if ($total > self::MAX_TOTAL) {
                throw new ApiError(413, 'full');
            }
            self::write(self::file($garden['id'], $id), $data);
            $db->prepare('INSERT INTO sync_photo (garden_id, id, size) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE size = VALUES(size)')
                ->execute([$garden['id'], $id, $size]);
            $db->prepare('UPDATE garden SET photo_bytes = ? WHERE id = ?')->execute([$total, $garden['id']]);
        });
    }

    /** The path of the file to send. */
    public static function get(PDO $db, array $garden, string $id): string
    {
        $file = self::file($garden['id'], $id);
        if (self::size($db, $garden['id'], $id) === 0 || !is_file($file)) {
            throw new ApiError(404, 'no_photo');
        }
        return $file;
    }

    public static function delete(PDO $db, array $garden, string $id): void
    {
        Database::transaction($db, static function () use ($db, $garden, $id): void {
            $db->prepare('SELECT id FROM garden WHERE id = ? FOR UPDATE')->execute([$garden['id']]);
            $size = self::size($db, $garden['id'], $id);
            $db->prepare('DELETE FROM sync_photo WHERE garden_id = ? AND id = ?')->execute([$garden['id'], $id]);
            $db->prepare('UPDATE garden SET photo_bytes = photo_bytes - ? WHERE id = ?')->execute([$size, $garden['id']]);
        });
        @unlink(self::file($garden['id'], $id));
    }

    public static function deleteAll(string $gardenId): void
    {
        $dir = self::folder($gardenId);
        foreach (glob("$dir/*") ?: [] as $file) {
            @unlink($file);
        }
        @rmdir($dir);
    }

    private static function size(PDO $db, string $gardenId, string $id): int
    {
        $query = $db->prepare('SELECT size FROM sync_photo WHERE garden_id = ? AND id = ?');
        $query->execute([$gardenId, $id]);
        return (int) $query->fetchColumn();
    }

    private static function folder(string $gardenId): string
    {
        $root = self::$root ?? (Config::dir() ?? throw new ApiError(503, 'not_configured')) . '/photos';
        $hex = bin2hex($gardenId);
        return "$root/" . substr($hex, 0, 2) . "/$hex";
    }

    private static function file(string $gardenId, string $id): string
    {
        return self::folder($gardenId) . '/' . bin2hex($id);
    }

    /** Through a second file, so that a request that breaks off never leaves half a photo. */
    private static function write(string $file, string $data): void
    {
        if (!is_dir(dirname($file)) && !@mkdir(dirname($file), 0700, true) && !is_dir(dirname($file))) {
            throw new RuntimeException('cannot make the photo folder');
        }
        $new = $file . '-' . bin2hex(random_bytes(4));
        if (@file_put_contents($new, $data) !== strlen($data) || !@rename($new, $file)) {
            @unlink($new);
            throw new RuntimeException('cannot store the photo');
        }
    }
}
