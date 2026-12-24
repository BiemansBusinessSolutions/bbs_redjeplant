<?php
// Connects a Google Play subscription to a garden. The app sends the purchase token; GooglePlay.php asks Google what
// it is worth; Subscriptions keeps the answer. Google is asked again when it matters, so no notifications are needed.
declare(strict_types=1);

final class GoogleBilling
{
    /** Tokens one address may hand in on one day. */
    private const MAX_TRIES = 60;
    /** Google brings a failed payment back to life for at most this long after the paid period. */
    private const RECOVER_DAYS = 60;

    /** The route of /v1/billing/google. @return array<string, mixed> */
    public static function handle(PDO $db, string $method, ?GooglePlay $play = null): array
    {
        if ($method === 'GET') {
            return ['available' => $play !== null || self::isReady()];
        }
        if ($method !== 'POST') {
            throw new ApiError(405, 'method_not_allowed');
        }
        $garden = Garden::authenticate($db);
        $body = Api::json(4096);
        if (!GooglePlay::isToken($body['token'] ?? null)) {
            throw new ApiError(400, 'bad_request');
        }
        RateLimit::hit($db, 'google', self::MAX_TRIES);
        try {
            self::claim($db, $play ?? self::play(), $garden, $body['token'], ($body['move'] ?? false) === true);
        } catch (GooglePlayError $e) {
            error_log('google play: ' . $e->getMessage());
            throw new ApiError(503, 'google_unavailable');
        }
        return ['subscription' => Subscriptions::forGarden($db, $garden['id'])];
    }

    /** Whether purchases can be checked. Without that the app has no subscription to offer. */
    private static function isReady(): bool
    {
        try {
            self::play();
            return true;
        } catch (ApiError) {
            return false;
        }
    }

    /**
     * Gives $garden the subscription behind $token.
     * @param bool $move the user asked to take the subscription away from the garden that has it, for example because
     *        the plant code of that one is lost. Whoever holds the token is signed in to the Google account that pays.
     */
    public static function claim(PDO $db, GooglePlay $play, array $garden, string $token, bool $move): void
    {
        $state = $play->subscription($token, time()) ?? throw new ApiError(404, 'unknown_purchase');
        if ($state['status'] === 'pending') {
            throw new ApiError(409, 'payment_pending');
        }
        $owner = self::owner($db, $token);
        if ($owner === null && $state['replaces'] !== null) {
            $owner = self::owner($db, $state['replaces']);
        }
        // Without an owner the purchase is new, and Google says which garden it was made for. A subscription that was
        // started again in the Play Store itself has no name on it.
        $mine = $owner !== null ? $owner === $garden['id'] : in_array($state['account'], [null, $garden['billing_ref']], true);
        if (!$mine && !$move) {
            throw new ApiError(409, 'other_garden');
        }
        // Nobody pays twice. Google gives the money back for a purchase that is not acknowledged.
        $other = $db->prepare("SELECT 1 FROM subscription WHERE garden_id = ? AND provider NOT IN ('google', 'gift') AND renews = 1 AND access_until > UTC_TIMESTAMP()");
        $other->execute([$garden['id']]);
        if ($owner !== $garden['id'] && $other->fetchColumn() !== false) {
            throw new ApiError(409, 'has_subscription');
        }
        self::store($db, $play, $garden['billing_ref'], $token, $state);
    }

    /**
     * Asks Google again about the subscription of this garden when the paid period is over, and otherwise once a day,
     * to see that it was cancelled or refunded. When Google does not answer, what is known stays.
     * @param ?Closure(): GooglePlay $play made only when it is needed
     */
    public static function refresh(PDO $db, string $gardenId, bool $now = false, ?Closure $play = null): void
    {
        self::ask($db, 's.garden_id = ? AND s.access_until > UTC_TIMESTAMP() - INTERVAL ' . self::RECOVER_DAYS . ' DAY AND p.checked_at < ' . ($now
            ? 'UTC_TIMESTAMP() - INTERVAL 5 SECOND'
            : 'IF(s.access_until > UTC_TIMESTAMP(), UTC_TIMESTAMP() - INTERVAL 1 DAY, UTC_TIMESTAMP() - INTERVAL 10 MINUTE)'), [$gardenId], $play);
    }

    /**
     * For gardens that no device opened for a while: they can still be paid for, and then their plants must not be
     * cleaned up. A few at a time, once a day.
     */
    public static function refreshQuiet(PDO $db, ?Closure $play = null): void
    {
        self::ask($db, 's.renews = 1 AND s.access_until < UTC_TIMESTAMP() - INTERVAL 1 DAY AND p.checked_at < UTC_TIMESTAMP() - INTERVAL 5 DAY', [], $play);
    }

    private static function ask(PDO $db, string $where, array $values, ?Closure $play): void
    {
        $query = $db->prepare(
            "SELECT p.external_id, p.purchase_token, g.billing_ref FROM google_purchase p
             JOIN subscription s ON s.provider = p.provider AND s.external_id = p.external_id
             JOIN garden g ON g.id = s.garden_id WHERE $where ORDER BY p.checked_at LIMIT 10"
        );
        $query->execute($values);
        $rows = $query->fetchAll();
        if ($rows === []) {
            return;
        }
        // First, so that devices that ask at the same moment, or trouble at Google, do not make a queue.
        $checked = $db->prepare('UPDATE google_purchase SET checked_at = UTC_TIMESTAMP() WHERE external_id = ?');
        foreach ($rows as $row) {
            $checked->execute([$row['external_id']]);
        }
        try {
            $google = $play === null ? self::play() : $play();
            foreach ($rows as $row) {
                $state = $google->subscription($row['purchase_token'], time());
                // Gone at Google: over since long.
                $state ??= ['paid' => false, 'period_end' => 0, 'renews' => false, 'replaces' => null, 'acknowledge' => false, 'status' => 'ended'];
                self::store($db, $google, Database::uuid($row['billing_ref']), $row['purchase_token'], $state);
            }
        } catch (GooglePlayError | ApiError $e) {
            error_log('google play: ' . $e->getMessage());
        }
    }

    public static function play(): GooglePlay
    {
        return new GooglePlay(Config::load('google-play'));
    }

    /** @param array<string, mixed> $state see GooglePlay::subscription() */
    private static function store(PDO $db, GooglePlay $play, string $billingRef, string $token, array $state): void
    {
        $id = hash('sha256', $token);
        // Not paid any more before the end of the period: a refund, or a payment on hold. Then access stops now.
        $until = $state['paid'] ? $state['period_end'] : min($state['period_end'], time());
        $end = $db->prepare("SELECT UNIX_TIMESTAMP(access_until) FROM subscription WHERE provider = 'google' AND external_id = ?");
        $end->execute([$id]);
        $known = $end->fetchColumn();
        if ($until <= 0) {
            if ($known === false) {
                throw new ApiError(404, 'unknown_purchase');
            }
            $until = min((int) $known, time());
        }
        // A payment on hold can still come through, so that one is not over yet.
        $renews = $state['renews'] && $state['status'] !== 'ended';
        if (!Subscriptions::set($db, $billingRef, 'google', $id, new DateTimeImmutable("@$until"), $renews)) {
            throw new ApiError(401, 'unknown_garden');
        }
        $db->prepare('INSERT INTO google_purchase (external_id, purchase_token, checked_at) VALUES (?, ?, UTC_TIMESTAMP())
            ON DUPLICATE KEY UPDATE checked_at = VALUES(checked_at)')->execute([$id, $token]);
        if ($state['replaces'] !== null) {
            $db->prepare("DELETE FROM subscription WHERE provider = 'google' AND external_id = ?")->execute([hash('sha256', $state['replaces'])]);
        }
        if ($state['acknowledge']) {
            try {
                $play->acknowledge($token);
            } catch (GooglePlayError $e) {
                // Tried again: checked_at goes back, so the next request of this garden asks again. Google gives 3 days.
                error_log('google play: ' . $e->getMessage());
                $db->prepare('UPDATE google_purchase SET checked_at = UTC_TIMESTAMP() - INTERVAL 23 HOUR WHERE external_id = ?')->execute([$id]);
            }
        }
    }

    /** The id of the garden that has the subscription behind $token. */
    private static function owner(PDO $db, string $token): ?string
    {
        $query = $db->prepare("SELECT garden_id FROM subscription WHERE provider = 'google' AND external_id = ?");
        $query->execute([hash('sha256', $token)]);
        $id = $query->fetchColumn();
        return $id === false ? null : $id;
    }
}
