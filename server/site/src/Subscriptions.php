<?php
// Whether a garden is paid for. The payment code (Stripe, Google Play, App Store) calls set() after it asked the
// provider for the current state; sync only asks forGarden(). See shared/sync/SPEC.md, Subscriptions.
declare(strict_types=1);

final class Subscriptions
{
    public const PROVIDERS = ['stripe', 'google', 'apple', 'gift'];
    /** How long the data stays, readable, after a subscription ended (ADR 0010). */
    public const KEEP_DAYS = 90;

    /**
     * Stores the state of one subscription. Safe to repeat. Returns false when no garden has this billing_ref.
     * @param string $billingRef the UUID the provider got when the subscription was made
     * @param DateTimeInterface $accessUntil sync works until then: the end of the paid period plus any grace
     */
    public static function set(PDO $db, string $billingRef, string $provider, string $externalId, DateTimeInterface $accessUntil, bool $renews): bool
    {
        if (!in_array($provider, self::PROVIDERS, true) || $externalId === '' || strlen($externalId) > 191) {
            throw new InvalidArgumentException('bad subscription');
        }
        $ref = preg_match('/^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/D', $billingRef) === 1 ? (string) hex2bin(str_replace('-', '', $billingRef)) : '';
        return Database::transaction($db, static function () use ($db, $ref, $provider, $externalId, $accessUntil, $renews): bool {
            $find = $db->prepare('SELECT id FROM garden WHERE billing_ref = ? FOR UPDATE');
            $find->execute([$ref]);
            $garden = $find->fetchColumn();
            if ($garden === false) {
                return false;
            }
            $db->prepare(
                'INSERT INTO subscription (provider, external_id, garden_id, access_until, renews, updated_at) VALUES (?, ?, ?, ?, ?, UTC_TIMESTAMP())
                 ON DUPLICATE KEY UPDATE garden_id = VALUES(garden_id), access_until = VALUES(access_until), renews = VALUES(renews), updated_at = VALUES(updated_at)'
            )->execute([$provider, $externalId, $garden, gmdate('Y-m-d H:i:s', $accessUntil->getTimestamp()), $renews ? 1 : 0]);
            return true;
        });
    }

    /**
     * @return array{state: string, provider: ?string, until: ?string, renews: bool, kept_until: ?string}
     *   state: `active`; `lapsed`: reading and deleting only, until kept_until; `none`: never paid for.
     */
    public static function forGarden(PDO $db, string $gardenId): array
    {
        $query = $db->prepare('SELECT provider, access_until, renews FROM subscription WHERE garden_id = ? ORDER BY access_until DESC');
        $query->execute([$gardenId]);
        $rows = $query->fetchAll();
        if ($rows === []) {
            return ['state' => 'none', 'provider' => null, 'until' => null, 'renews' => false, 'kept_until' => null];
        }
        $until = new DateTimeImmutable($rows[0]['access_until'], new DateTimeZone('UTC'));
        $active = $until->getTimestamp() > time();
        return [
            'state' => $active ? 'active' : 'lapsed',
            'provider' => $rows[0]['provider'],
            'until' => $until->format('Y-m-d\TH:i:s\Z'),
            'renews' => in_array(1, array_map('intval', array_column($rows, 'renews')), true),
            'kept_until' => $active ? null : $until->modify('+' . self::KEEP_DAYS . ' days')->format('Y-m-d\TH:i:s\Z'),
        ];
    }

    /** For everything that stores more: 402 without a subscription that is active now. */
    public static function required(PDO $db, string $gardenId): void
    {
        if (self::forGarden($db, $gardenId)['state'] !== 'active') {
            throw new ApiError(402, 'subscription_required');
        }
    }
}
