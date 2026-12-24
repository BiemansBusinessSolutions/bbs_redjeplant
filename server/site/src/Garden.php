<?php
// A garden is one set of plants that syncs between devices. There are no accounts: whoever has the plant code can
// open it. The server gets an id and a secret that the device derives from the code, and never the code or the
// key that the plants are encrypted with (shared/sync/SPEC.md).
declare(strict_types=1);

final class Garden
{
    private const TOKEN = '/^Bearer rjp1\.([0-9a-f]{32})\.([0-9a-f]{64})$/D';
    /** New gardens a day from one address. */
    private const MAX_NEW = 20;

    /**
     * The garden of this request, from its Authorization header.
     * @return array{id: string, billing_ref: string, epoch: string, seq: int, record_count: int, photo_bytes: int}
     *   id: 16 bytes. billing_ref: a UUID as text, the only name payment providers may get.
     * @throws ApiError 401 when there is no such garden or the secret is wrong; the answer does not say which.
     */
    public static function authenticate(PDO $db, ?string $header = null): array
    {
        [$id, $secret] = self::token($header);
        $garden = self::find($db, $id, $secret);
        if ($garden === null) {
            throw new ApiError(401, 'unknown_garden');
        }
        return $garden;
    }

    /** Makes the garden of this request, or finds it when it is there already. Same result as authenticate(). */
    public static function create(PDO $db, ?string $header = null, ?string $address = null): array
    {
        [$id, $secret] = self::token($header);
        $garden = self::find($db, $id, $secret);
        if ($garden !== null) {
            return $garden;
        }
        RateLimit::hit($db, 'garden', self::MAX_NEW, $address);
        // IGNORE: another request of the same device can be just ahead. With another secret, find() refuses it.
        $db->prepare('INSERT IGNORE INTO garden (id, auth_hash, billing_ref, epoch, created_at) VALUES (?, ?, ?, ?, UTC_TIMESTAMP())')
            ->execute([$id, hash('sha256', $secret, true), Database::newUuid(), Database::newUuid()]);
        return self::find($db, $id, $secret) ?? throw new ApiError(401, 'unknown_garden');
    }

    /** What a device may know about its garden. @return array<string, mixed> */
    public static function describe(PDO $db, array $garden): array
    {
        return [
            'epoch' => $garden['epoch'],
            'billing_ref' => $garden['billing_ref'],
            'seq' => $garden['seq'],
            'records' => $garden['record_count'],
            'photo_bytes' => $garden['photo_bytes'],
            'photo_bytes_max' => Photos::MAX_TOTAL,
            'subscription' => Subscriptions::forGarden($db, $garden['id']),
        ];
    }

    /**
     * Gives this garden the subscription of another one, whose token is $from: for a new plant code after a device got
     * lost. The billing_ref moves along, because the payment provider knows the subscription by it.
     */
    public static function takeOver(PDO $db, array $garden, string $from): void
    {
        $old = self::authenticate($db, "Bearer $from");
        if ($old['id'] === $garden['id']) {
            throw new ApiError(400, 'bad_request');
        }
        Database::transaction($db, static function () use ($db, $garden, $old): void {
            // Always in the same order, so that two of these cannot wait for each other.
            $lock = $db->prepare('SELECT id, billing_ref FROM garden WHERE id IN (?, ?) ORDER BY id FOR UPDATE');
            $lock->execute([$garden['id'], $old['id']]);
            $refs = array_column($lock->fetchAll(), 'billing_ref', 'id');
            if (count($refs) !== 2) {
                throw new ApiError(401, 'unknown_garden');
            }
            $has = $db->prepare('SELECT count(*) FROM subscription WHERE garden_id = ?');
            $has->execute([$old['id']]);
            if ((int) $has->fetchColumn() === 0) {
                return; // Nothing to move, or it was moved by an earlier try.
            }
            $has->execute([$garden['id']]);
            if ((int) $has->fetchColumn() > 0) {
                throw new ApiError(409, 'has_subscription');
            }
            $set = $db->prepare('UPDATE garden SET billing_ref = ? WHERE id = ?');
            $set->execute([Database::newUuid(), $old['id']]);
            $set->execute([$refs[$old['id']], $garden['id']]);
            $db->prepare('UPDATE subscription SET garden_id = ? WHERE garden_id = ?')->execute([$garden['id'], $old['id']]);
        });
    }

    /** Deletes the garden and everything in it. Refused while a subscription would go on costing money. */
    public static function delete(PDO $db, array $garden): void
    {
        Database::transaction($db, static function () use ($db, $garden): void {
            $db->prepare('SELECT id FROM garden WHERE id = ? FOR UPDATE')->execute([$garden['id']]);
            if (Subscriptions::forGarden($db, $garden['id'])['renews']) {
                throw new ApiError(409, 'subscription_renews');
            }
            $db->prepare('DELETE FROM garden WHERE id = ?')->execute([$garden['id']]);
        });
        Photos::deleteAll($garden['id']);
    }

    /** Once a day: removes what nobody pays for any more (90 days, ADR 0010) and what was never paid for. */
    public static function cleanUp(PDO $db): void
    {
        if (!RateLimit::first($db, 'clean-up')) {
            return;
        }
        GoogleBilling::refreshQuiet($db);
        $old = $db->query(
            'SELECT g.id FROM garden g LEFT JOIN subscription s ON s.garden_id = g.id
             GROUP BY g.id, g.created_at
             HAVING (count(s.garden_id) = 0 AND g.created_at < UTC_TIMESTAMP() - INTERVAL 30 DAY)
                 OR (max(s.renews) = 0 AND max(s.access_until) < UTC_TIMESTAMP() - INTERVAL ' . Subscriptions::KEEP_DAYS . ' DAY)
                 OR max(s.access_until) < UTC_TIMESTAMP() - INTERVAL 1 YEAR
             LIMIT 200'
        )->fetchAll(PDO::FETCH_COLUMN);
        foreach ($old as $id) {
            $db->prepare('DELETE FROM garden WHERE id = ?')->execute([$id]);
            Photos::deleteAll($id);
        }
    }

    /** @return array{0: string, 1: string} the id and the secret, as bytes */
    private static function token(?string $header): array
    {
        $header ??= (string) ($_SERVER['HTTP_AUTHORIZATION'] ?? $_SERVER['REDIRECT_HTTP_AUTHORIZATION'] ?? '');
        if (preg_match(self::TOKEN, $header, $m) !== 1) {
            throw new ApiError(401, 'unknown_garden');
        }
        return [(string) hex2bin($m[1]), (string) hex2bin($m[2])];
    }

    private static function find(PDO $db, string $id, string $secret): ?array
    {
        $query = $db->prepare('SELECT * FROM garden WHERE id = ?');
        $query->execute([$id]);
        $row = $query->fetch();
        if ($row === false || !hash_equals($row['auth_hash'], hash('sha256', $secret, true))) {
            return null;
        }
        return [
            'id' => $row['id'],
            'billing_ref' => Database::uuid($row['billing_ref']),
            'epoch' => Database::uuid($row['epoch']),
            'seq' => (int) $row['seq'],
            'record_count' => (int) $row['record_count'],
            'photo_bytes' => (int) $row['photo_bytes'],
        ];
    }
}
