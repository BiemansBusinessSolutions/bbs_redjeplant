<?php
// The encrypted records of a garden (shared/sync/SPEC.md, Records). The server orders them and refuses a change that
// was made without knowing the last one; it does not know what they hold.
declare(strict_types=1);

final class Records
{
    /** One record, encrypted. A photo's cut-out takes 11 kB, and all else far less. */
    public const MAX_SIZE = 64 * 1024;
    public const MAX_PUSH = 200;
    public const MAX_PUSH_BYTES = 4 * 1024 * 1024;
    private const MAX_RECORDS = 200_000;
    private const PAGE = 500;
    private const PAGE_BYTES = 2 * 1024 * 1024;

    /**
     * The records that changed after $since, oldest change first.
     * @return array{epoch: string, next: int, more: bool, records: list<array{id: string, version: int, data: string}>}
     */
    public static function since(PDO $db, array $garden, int $since): array
    {
        $query = $db->prepare('SELECT id, seq, version, data FROM sync_record WHERE garden_id = ? AND seq > ? AND seq <= ? ORDER BY seq LIMIT ' . (self::PAGE + 1));
        $query->execute([$garden['id'], $since, $garden['seq']]);
        $records = [];
        $bytes = 0;
        $next = $garden['seq'];
        $more = false;
        while (($row = $query->fetch()) !== false) {
            $bytes += strlen($row['data']);
            if ($records !== [] && (count($records) === self::PAGE || $bytes > self::PAGE_BYTES)) {
                $more = true;
                break;
            }
            $records[] = ['id' => bin2hex($row['id']), 'version' => (int) $row['version'], 'data' => base64_encode($row['data'])];
            $last = (int) $row['seq'];
        }
        $query->closeCursor();
        return ['epoch' => $garden['epoch'], 'next' => $more ? $last : $next, 'more' => $more, 'records' => $records];
    }

    /**
     * Stores changed records. Each names the version it was based on (0: new); when the server has another one, that
     * record is a conflict and stays as it was. The others are stored.
     * @return array{epoch: string, results: list<array{id: string, ok: bool, version: int}>}
     */
    public static function push(PDO $db, array $garden, mixed $records): array
    {
        $changes = self::validate($records);
        $results = Database::transaction($db, static function () use ($db, $garden, $changes): array {
            // The lock puts all changes of a garden in one line, so a device never sees seq 8 before seq 7.
            $lock = $db->prepare('SELECT seq, record_count, epoch FROM garden WHERE id = ? FOR UPDATE');
            $lock->execute([$garden['id']]);
            $row = $lock->fetch();
            if ($row === false) {
                throw new ApiError(401, 'unknown_garden');
            }
            [$seq, $count] = [(int) $row['seq'], (int) $row['record_count']];
            $find = $db->prepare('SELECT version FROM sync_record WHERE garden_id = ? AND id = ?');
            $insert = $db->prepare('INSERT INTO sync_record (garden_id, id, seq, version, data) VALUES (?, ?, ?, 1, ?)');
            $update = $db->prepare('UPDATE sync_record SET seq = ?, version = ?, data = ? WHERE garden_id = ? AND id = ?');
            $results = [];
            foreach ($changes as [$id, $base, $data]) {
                $find->execute([$garden['id'], $id]);
                $version = (int) $find->fetchColumn();
                $ok = $version === $base;
                if ($ok) {
                    $seq++;
                    if ($version === 0) {
                        if (++$count > self::MAX_RECORDS) {
                            throw new ApiError(413, 'full');
                        }
                        $insert->execute([$garden['id'], $id, $seq, $data]);
                    } else {
                        $update->execute([$seq, $version + 1, $data, $garden['id'], $id]);
                    }
                    $version++;
                }
                $results[] = ['id' => bin2hex($id), 'ok' => $ok, 'version' => $version];
            }
            $db->prepare('UPDATE garden SET seq = ?, record_count = ? WHERE id = ?')->execute([$seq, $count, $garden['id']]);
            return $results;
        });
        return ['epoch' => $garden['epoch'], 'results' => $results];
    }

    /** @return list<array{0: string, 1: int, 2: string}> id, base version, data */
    private static function validate(mixed $records): array
    {
        $bad = new ApiError(400, 'bad_request');
        if (!is_array($records) || !array_is_list($records) || $records === [] || count($records) > self::MAX_PUSH) {
            throw $bad;
        }
        $changes = [];
        foreach ($records as $record) {
            $id = is_array($record) ? ($record['id'] ?? null) : null;
            $base = is_array($record) ? ($record['base'] ?? null) : null;
            $data = is_array($record) ? ($record['data'] ?? null) : null;
            if (!is_string($id) || preg_match('/^[0-9a-f]{32}$/D', $id) !== 1 || isset($changes[$id]) || !is_int($base) || $base < 0 || !is_string($data)) {
                throw $bad;
            }
            $bytes = base64_decode($data, true);
            if ($bytes === false || strlen($bytes) < 42 || strlen($bytes) > self::MAX_SIZE) {
                throw $bad;
            }
            $changes[$id] = [(string) hex2bin($id), $base, $bytes];
        }
        return array_values($changes);
    }
}
