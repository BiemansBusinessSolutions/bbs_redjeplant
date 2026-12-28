<?php
// Where a plant code waits for a new device that showed a QR code (shared/sync/SPEC.md, Connecting with a QR code). It is sealed
// for the key in that QR code, which the server never gets.
declare(strict_types=1);

final class Pairing
{
    private const MINUTES = 10;
    private const MAX_SIZE = 256;

    /** A garden has at most one waiting. The first answer to a QR code counts, also when another garden sends one. */
    public static function put(PDO $db, array $garden, string $id, mixed $data): void
    {
        $bytes = is_string($data) ? base64_decode($data, true) : false;
        if ($bytes === false || $bytes === '' || strlen($bytes) > self::MAX_SIZE) {
            throw new ApiError(400, 'bad_request');
        }
        self::cleanUp($db);
        Database::transaction($db, static function () use ($db, $garden, $id, $bytes): void {
            $db->prepare('DELETE FROM sync_pair WHERE garden_id = ?')->execute([$garden['id']]);
            $add = $db->prepare('INSERT IGNORE INTO sync_pair (id, garden_id, data, expires_at) VALUES (?, ?, ?, UTC_TIMESTAMP() + INTERVAL ' . self::MINUTES . ' MINUTE)');
            $add->execute([$id, $garden['id'], $bytes]);
            if ($add->rowCount() !== 1) {
                throw new ApiError(409, 'answered');
            }
        });
    }

    /** What waits under this id, in base64, or null. */
    public static function get(PDO $db, string $id): ?string
    {
        $query = $db->prepare('SELECT data FROM sync_pair WHERE id = ? AND expires_at > UTC_TIMESTAMP()');
        $query->execute([$id]);
        $data = $query->fetchColumn();
        return $data === false ? null : base64_encode($data);
    }

    public static function cleanUp(PDO $db): void
    {
        $db->exec('DELETE FROM sync_pair WHERE expires_at <= UTC_TIMESTAMP()');
    }
}
