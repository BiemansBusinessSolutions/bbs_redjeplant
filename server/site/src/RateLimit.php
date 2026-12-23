<?php
// Counts per day how often something happened, so that one address cannot fill the server. Addresses are stored
// only as a keyed hash that is another one every day, and removed the day after.
declare(strict_types=1);

final class RateLimit
{
    public static function hit(PDO $db, string $what, int $max, ?string $address = null): void
    {
        $address ??= (string) ($_SERVER['HTTP_CF_CONNECTING_IP'] ?? $_SERVER['REMOTE_ADDR'] ?? '');
        if (self::count($db, "$what|" . self::network($address)) > $max) {
            throw new ApiError(429, 'try_tomorrow');
        }
    }

    /** True for the first call of the day. */
    public static function first(PDO $db, string $what): bool
    {
        $first = self::count($db, $what) === 1;
        if ($first) {
            $db->prepare('DELETE FROM rate_limit WHERE day < ?')->execute([gmdate('Y-m-d')]);
        }
        return $first;
    }

    private static function count(PDO $db, string $what): int
    {
        $day = gmdate('Y-m-d');
        // Keyed, because a plain hash of an address is easy to undo.
        $bucket = hash_hmac('sha256', "$what|$day", Database::secret(), true);
        $db->prepare('INSERT INTO rate_limit (bucket, day, hits) VALUES (?, ?, 1) ON DUPLICATE KEY UPDATE hits = hits + 1')->execute([$bucket, $day]);
        $query = $db->prepare('SELECT hits FROM rate_limit WHERE bucket = ?');
        $query->execute([$bucket]);
        return (int) $query->fetchColumn();
    }

    /** An IPv6 user has a whole /64, so that counts as one address. */
    private static function network(string $address): string
    {
        $bytes = @inet_pton($address);
        return $bytes === false ? 'unknown' : bin2hex(strlen($bytes) === 16 ? substr($bytes, 0, 8) : $bytes);
    }
}
