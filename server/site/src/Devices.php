<?php
// The devices of a garden (shared/sync/SPEC.md, Devices). The server knows a random id per device; its name is encrypted.
// A device that was removed gets no answer any more, until it is connected again with the plant code, under a new id.
declare(strict_types=1);

final class Devices
{
    /** More than anybody has. Above it the one that came first leaves the list, and comes back when it syncs. */
    private const MAX = 50;
    private const MAX_REMOVED = 200;
    private const MAX_SIZE = 1024;

    /** @return list<array{id: string, data: string}> in the order in which they came */
    public static function of(PDO $db, string $gardenId): array
    {
        $query = $db->prepare('SELECT id, data FROM sync_device WHERE garden_id = ? AND removed = 0 ORDER BY n');
        $query->execute([$gardenId]);
        return array_map(static fn (array $row): array => ['id' => bin2hex($row['id']), 'data' => base64_encode($row['data'])], $query->fetchAll());
    }

    public static function isRemoved(PDO $db, string $gardenId, string $id): bool
    {
        $query = $db->prepare('SELECT removed FROM sync_device WHERE garden_id = ? AND id = ?');
        $query->execute([$gardenId, $id]);
        return (int) $query->fetchColumn() === 1;
    }

    /** A device writes about itself. */
    public static function put(PDO $db, array $garden, mixed $data): void
    {
        $bytes = is_string($data) ? base64_decode($data, true) : false;
        if ($garden['device'] === null || $bytes === false || $bytes === '' || strlen($bytes) > self::MAX_SIZE) {
            throw new ApiError(400, 'bad_request');
        }
        Database::transaction($db, static function () use ($db, $garden, $bytes): void {
            $db->prepare('SELECT id FROM garden WHERE id = ? FOR UPDATE')->execute([$garden['id']]);
            // It can have been removed just now, and stays so.
            $db->prepare(
                'INSERT INTO sync_device (garden_id, id, data) VALUES (?, ?, ?)
                 ON DUPLICATE KEY UPDATE data = IF(removed = 1, NULL, VALUES(data))'
            )->execute([$garden['id'], $garden['device'], $bytes]);
            self::keepNewest($db, $garden['id'], 0, self::MAX);
        });
    }

    /** Shuts a device out. One that takes itself off the list only leaves. */
    public static function remove(PDO $db, array $garden, string $id): void
    {
        Database::transaction($db, static function () use ($db, $garden, $id): void {
            $db->prepare('SELECT id FROM garden WHERE id = ? FOR UPDATE')->execute([$garden['id']]);
            if ($id === $garden['device']) {
                $db->prepare('DELETE FROM sync_device WHERE garden_id = ? AND id = ?')->execute([$garden['id'], $id]);
                return;
            }
            $db->prepare('UPDATE sync_device SET removed = 1, data = NULL WHERE garden_id = ? AND id = ?')->execute([$garden['id'], $id]);
            self::keepNewest($db, $garden['id'], 1, self::MAX_REMOVED);
        });
    }

    private static function keepNewest(PDO $db, string $gardenId, int $removed, int $max): void
    {
        $last = $db->prepare("SELECT n FROM sync_device WHERE garden_id = ? AND removed = ? ORDER BY n DESC LIMIT 1 OFFSET $max");
        $last->execute([$gardenId, $removed]);
        $n = $last->fetchColumn();
        if ($n !== false) {
            $db->prepare('DELETE FROM sync_device WHERE garden_id = ? AND removed = ? AND n <= ?')->execute([$gardenId, $removed, $n]);
        }
    }
}
