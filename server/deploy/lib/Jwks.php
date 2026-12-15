<?php
declare(strict_types=1);

/**
 * GitHub's OIDC signing keys, cached in a file. Fetched at most once per TTL; when a token names a
 * key we do not know (GitHub rotated), the caller may force one refresh, but not more often than
 * once per $refreshFloor seconds, so garbage tokens cannot make us hammer GitHub.
 */
final class Jwks
{
    /** @var callable(): string */
    private $fetch;

    public function __construct(
        private readonly string $cacheFile,
        callable $fetch,
        private readonly int $ttl = 3600,
        private readonly int $refreshFloor = 60,
    ) {
        $this->fetch = $fetch;
    }

    public function get(int $now): array
    {
        $cached = JsonFile::read($this->cacheFile);
        if ($cached !== null && $now - (int) $cached['fetched_at'] < $this->ttl) {
            return $cached['jwks'];
        }
        return $this->fetchOrStale($now, $cached);
    }

    /** Forces a refetch unless the last fetch was less than $refreshFloor seconds ago. */
    public function refreshIfAllowed(int $now): ?array
    {
        $cached = JsonFile::read($this->cacheFile);
        if ($cached !== null && $now - (int) $cached['fetched_at'] < $this->refreshFloor) {
            return null;
        }
        return $this->fetchOrStale($now, $cached);
    }

    private function fetchOrStale(int $now, ?array $cached): array
    {
        try {
            $jwks = json_decode(($this->fetch)(), true);
            if (!is_array($jwks) || !is_array($jwks['keys'] ?? null)) {
                throw new RuntimeException('JWKS without keys');
            }
        } catch (Throwable $e) {
            if ($cached !== null) {
                return $cached['jwks'];
            }
            throw new DeployError('cannot fetch JWKS: ' . $e->getMessage(), 502);
        }
        JsonFile::write($this->cacheFile, ['fetched_at' => $now, 'jwks' => $jwks]);
        return $jwks;
    }
}
