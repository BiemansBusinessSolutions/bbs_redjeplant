<?php
declare(strict_types=1);

/**
 * Verifies GitHub Actions OIDC tokens (RS256 JWTs) without any library.
 *
 * GitHub fixes the algorithm (RS256); we accept nothing else, so an attacker cannot pick
 * "none" or an HMAC keyed with the public key. Every check fails closed with DeployError(401).
 */
final class Jwt
{
    public const LEEWAY = 60;
    public const MAX_AGE = 600;

    /**
     * @param array $jwks   decoded JWKS document: ['keys' => [...]]
     * @param array $expect iss, aud, repository_id, repository_owner_id, ref, environment,
     *                      job_workflow_ref, event_names (list)
     * @return array the verified claims
     */
    public static function verify(string $token, array $jwks, array $expect, int $now): array
    {
        $parts = explode('.', $token);
        if (count($parts) !== 3) {
            throw self::refuse('token must have three segments');
        }
        [$h, $p, $s] = $parts;
        $header = self::json(self::b64decode($h));
        $claims = self::json(self::b64decode($p));
        $signature = self::b64decode($s);

        if (($header['alg'] ?? null) !== 'RS256') {
            throw self::refuse('alg must be RS256');
        }
        $kid = $header['kid'] ?? null;
        if (!is_string($kid) || $kid === '') {
            throw self::refuse('kid missing');
        }
        $jwk = self::findKey($jwks, $kid);
        if ($jwk === null) {
            throw self::refuse('unknown kid');
        }
        if (openssl_verify("$h.$p", $signature, self::jwkToPem($jwk), OPENSSL_ALGO_SHA256) !== 1) {
            throw self::refuse('bad signature');
        }

        self::checkTimes($claims, $now);
        self::checkClaims($claims, $expect);
        return $claims;
    }

    /** The header's kid, read without verifying anything; used to decide on a JWKS refresh. */
    public static function headerKid(string $token): ?string
    {
        $h = explode('.', $token)[0];
        $header = json_decode((string) base64_decode(strtr($h, '-_', '+/'), true), true);
        return is_array($header) && is_string($header['kid'] ?? null) ? $header['kid'] : null;
    }

    /** True when the JWKS holds an RSA key with this kid. */
    public static function hasKey(array $jwks, string $kid): bool
    {
        return self::findKey($jwks, $kid) !== null;
    }

    /** Builds a SubjectPublicKeyInfo PEM from an RSA JWK (n, e). */
    public static function jwkToPem(array $jwk): string
    {
        if (($jwk['kty'] ?? null) !== 'RSA' || !is_string($jwk['n'] ?? null) || !is_string($jwk['e'] ?? null)) {
            throw self::refuse('not an RSA key');
        }
        $rsaKey = self::der(0x30, self::derInteger(self::b64decode($jwk['n'])) . self::derInteger(self::b64decode($jwk['e'])));
        $algorithm = self::der(0x30, self::der(0x06, "\x2a\x86\x48\x86\xf7\x0d\x01\x01\x01") . "\x05\x00");
        $spki = self::der(0x30, $algorithm . self::der(0x03, "\x00" . $rsaKey));
        return "-----BEGIN PUBLIC KEY-----\n" . chunk_split(base64_encode($spki), 64, "\n") . "-----END PUBLIC KEY-----\n";
    }

    private static function findKey(array $jwks, string $kid): ?array
    {
        foreach ($jwks['keys'] ?? [] as $key) {
            if (is_array($key) && ($key['kid'] ?? null) === $kid && ($key['kty'] ?? null) === 'RSA') {
                return $key;
            }
        }
        return null;
    }

    private static function checkTimes(array $claims, int $now): void
    {
        foreach (['exp', 'nbf', 'iat'] as $name) {
            if (!is_int($claims[$name] ?? null)) {
                throw self::refuse("$name missing or not an integer");
            }
        }
        if ($claims['exp'] + self::LEEWAY < $now) {
            throw self::refuse('token expired');
        }
        if ($claims['nbf'] - self::LEEWAY > $now) {
            throw self::refuse('token not yet valid');
        }
        if ($claims['iat'] - self::LEEWAY > $now || $now - $claims['iat'] > self::MAX_AGE) {
            throw self::refuse('token too old or issued in the future');
        }
    }

    private static function checkClaims(array $claims, array $expect): void
    {
        $aud = $claims['aud'] ?? null;
        $audOk = is_string($aud) ? $aud === $expect['aud'] : (is_array($aud) && in_array($expect['aud'], $aud, true));
        if (!$audOk) {
            throw self::refuse('wrong aud');
        }
        foreach (['iss', 'repository_id', 'repository_owner_id', 'ref', 'environment', 'job_workflow_ref'] as $name) {
            $value = $claims[$name] ?? null;
            if (is_int($value)) {
                $value = (string) $value;
            }
            if (!is_string($value) || !hash_equals((string) $expect[$name], $value)) {
                throw self::refuse("wrong $name");
            }
        }
        if (!in_array($claims['event_name'] ?? null, $expect['event_names'], true)) {
            throw self::refuse('wrong event_name');
        }
    }

    private static function b64decode(string $data): string
    {
        if ($data === '' || !preg_match('/^[A-Za-z0-9_-]+$/D', $data)) {
            throw self::refuse('invalid base64url');
        }
        $decoded = base64_decode(strtr($data, '-_', '+/'), true);
        if ($decoded === false) {
            throw self::refuse('invalid base64url');
        }
        return $decoded;
    }

    private static function json(string $data): array
    {
        try {
            $value = json_decode($data, true, 16, JSON_THROW_ON_ERROR);
        } catch (JsonException) {
            throw self::refuse('invalid json');
        }
        if (!is_array($value)) {
            throw self::refuse('json is not an object');
        }
        return $value;
    }

    private static function derInteger(string $bytes): string
    {
        $bytes = ltrim($bytes, "\x00");
        if ($bytes === '' || (ord($bytes[0]) & 0x80)) {
            $bytes = "\x00" . $bytes;
        }
        return self::der(0x02, $bytes);
    }

    private static function der(int $tag, string $content): string
    {
        $length = strlen($content);
        if ($length < 0x80) {
            return chr($tag) . chr($length) . $content;
        }
        $lengthBytes = ltrim(pack('N', $length), "\x00");
        return chr($tag) . chr(0x80 | strlen($lengthBytes)) . $lengthBytes . $content;
    }

    private static function refuse(string $reason): DeployError
    {
        return new DeployError("token refused: $reason", 401);
    }
}
