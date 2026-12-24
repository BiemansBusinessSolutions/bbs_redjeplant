<?php
// Google Play as a way to pay for sync: asks the Google Play Developer API what a purchase token is worth.
// The app only hands over the token; nothing the app says about the purchase is trusted (SECURITY.md §6.2).
declare(strict_types=1);

/** Google could not be asked, or refused the question. Nothing is known about the purchase then. */
final class GooglePlayError extends RuntimeException {}

final class GooglePlay
{
    public const PACKAGE = 'nl.redjeplant.app';
    public const PRODUCT = 'sync';

    private const TOKEN_URL = 'https://oauth2.googleapis.com/token';
    private const SCOPE = 'https://www.googleapis.com/auth/androidpublisher';
    private const API = 'https://androidpublisher.googleapis.com/androidpublisher/v3/applications/';
    private const MAX_TOKEN = 1000;
    private const MAX_BYTES = 256 * 1024;

    private ?string $accessToken = null;

    /**
     * @param array{client_email: string, private_key: string} $account the service account key from Google Cloud,
     *        kept in untracked server config
     * @param ?Closure(string, string, list<string>, ?string): array{0: int, 1: string} $http method, URL, headers and
     *        body to status and body; for tests
     */
    public function __construct(private readonly array $account, private readonly ?Closure $http = null) {}

    /** Whether $token can be a purchase token at all. */
    public static function isToken(mixed $token): bool
    {
        return is_string($token) && strlen($token) <= self::MAX_TOKEN && preg_match('/^[A-Za-z0-9._-]{20,}$/D', $token) === 1;
    }

    /**
     * What the purchase is worth now, or null when Google does not know the token (any more).
     *
     * `paid` says whether sync is on until `period_end`. A cancelled subscription stays paid until its end, and Google's
     * grace period moves the end by itself. `replaces` is the token of the subscription that this one took over from.
     *
     * @return ?array{status: string, paid: bool, period_end: int, renews: bool, replaces: ?string, account: ?string, acknowledge: bool, test: bool}
     */
    public function subscription(string $token, int $now): ?array
    {
        if (!self::isToken($token)) {
            return null;
        }
        [$status, $body] = $this->api('GET', 'purchases/subscriptionsv2/tokens/' . rawurlencode($token));
        // 410: expired so long ago that Google dropped it. 400 and 404: not a token of this app.
        if ($status === 400 || $status === 404 || $status === 410) {
            return null;
        }
        if ($status !== 200) {
            throw new GooglePlayError("subscription: HTTP $status");
        }
        $purchase = json_decode($body, true);
        if (!is_array($purchase)) {
            throw new GooglePlayError('subscription: not JSON');
        }
        return self::read($purchase, $now);
    }

    /**
     * Tells Google that the purchase was received. Google refunds a purchase that nobody acknowledges within 3 days,
     * so this comes after the subscription is stored and is tried again at the next check.
     */
    public function acknowledge(string $token): void
    {
        [$status] = $this->api('POST', 'purchases/subscriptions/' . self::PRODUCT . '/tokens/' . rawurlencode($token) . ':acknowledge', '{}');
        if ($status < 200 || $status > 299) {
            throw new GooglePlayError("acknowledge: HTTP $status");
        }
    }

    /** @return ?array<string, mixed> see subscription() */
    public static function read(array $purchase, int $now): ?array
    {
        $end = 0;
        $renews = false;
        foreach (is_array($purchase['lineItems'] ?? null) ? $purchase['lineItems'] : [] as $item) {
            if (($item['productId'] ?? null) !== self::PRODUCT) {
                continue;
            }
            $end = max($end, (int) strtotime((string) ($item['expiryTime'] ?? '')));
            $renews = $renews || ($item['autoRenewingPlan']['autoRenewEnabled'] ?? false) === true;
        }
        $status = match ($purchase['subscriptionState'] ?? null) {
            'SUBSCRIPTION_STATE_ACTIVE' => 'active',
            'SUBSCRIPTION_STATE_IN_GRACE_PERIOD' => 'grace',
            'SUBSCRIPTION_STATE_CANCELED' => 'cancelled',
            'SUBSCRIPTION_STATE_PENDING' => 'pending',
            'SUBSCRIPTION_STATE_ON_HOLD' => 'on_hold',
            'SUBSCRIPTION_STATE_PAUSED' => 'paused',
            // Also a state that Google adds later: never paid by accident.
            default => 'ended',
        };
        $paid = in_array($status, ['active', 'grace', 'cancelled'], true) && $end > $now;
        if ($end === 0 && $status !== 'pending') {
            return null; // a purchase of something else than sync
        }
        $replaces = $purchase['linkedPurchaseToken'] ?? null;
        $account = $purchase['externalAccountIdentifiers']['obfuscatedExternalAccountId'] ?? null;
        return [
            'status' => $paid || in_array($status, ['pending', 'on_hold', 'paused'], true) ? $status : 'ended',
            'paid' => $paid,
            'period_end' => $end,
            'renews' => $renews,
            'replaces' => self::isToken($replaces) ? $replaces : null,
            'account' => is_string($account) ? $account : null,
            // Only a purchase that has been paid for may be acknowledged.
            'acknowledge' => $paid && ($purchase['acknowledgementState'] ?? null) === 'ACKNOWLEDGEMENT_STATE_PENDING',
            'test' => array_key_exists('testPurchase', $purchase),
        ];
    }

    /** @return array{0: int, 1: string} */
    private function api(string $method, string $path, ?string $body = null): array
    {
        $headers = ['Authorization: Bearer ' . $this->accessToken(), 'Accept: application/json'];
        if ($body !== null) {
            $headers[] = 'Content-Type: application/json';
        }
        return $this->request($method, self::API . self::PACKAGE . '/' . $path, $headers, $body);
    }

    /** An access token for this request, for a JWT signed with the service account's key (RFC 7523). */
    private function accessToken(): string
    {
        if ($this->accessToken !== null) {
            return $this->accessToken;
        }
        $key = openssl_pkey_get_private((string) ($this->account['private_key'] ?? ''));
        if ($key === false) {
            throw new GooglePlayError('the service account key does not load');
        }
        $now = time();
        $input = self::base64url(json_encode(['alg' => 'RS256', 'typ' => 'JWT'], JSON_THROW_ON_ERROR)) . '.'
            . self::base64url(json_encode([
                'iss' => (string) ($this->account['client_email'] ?? ''),
                'scope' => self::SCOPE,
                'aud' => self::TOKEN_URL,
                'iat' => $now,
                'exp' => $now + 600,
            ], JSON_THROW_ON_ERROR | JSON_UNESCAPED_SLASHES));
        if (!openssl_sign($input, $signature, $key, OPENSSL_ALGO_SHA256)) {
            throw new GooglePlayError('signing failed');
        }
        [$status, $body] = $this->request('POST', self::TOKEN_URL, ['Content-Type: application/x-www-form-urlencoded'], http_build_query([
            'grant_type' => 'urn:ietf:params:oauth:grant-type:jwt-bearer',
            'assertion' => $input . '.' . self::base64url($signature),
        ]));
        $token = json_decode($body, true)['access_token'] ?? null;
        if ($status !== 200 || !is_string($token) || $token === '') {
            throw new GooglePlayError("access token: HTTP $status");
        }
        return $this->accessToken = $token;
    }

    private static function base64url(string $data): string
    {
        return rtrim(strtr(base64_encode($data), '+/', '-_'), '=');
    }

    /** @return array{0: int, 1: string} */
    private function request(string $method, string $url, array $headers, ?string $body): array
    {
        if ($this->http !== null) {
            return ($this->http)($method, $url, $headers, $body);
        }
        $answer = '';
        $curl = curl_init($url);
        // CURLOPT_PROTOCOLS_STR needs libcurl 7.85; Infomaniak has 7.74 (see deploy/lib/Fetch.php).
        $set = curl_setopt_array($curl, [
            CURLOPT_CUSTOMREQUEST => $method,
            CURLOPT_HTTPHEADER => $headers,
            CURLOPT_PROTOCOLS => CURLPROTO_HTTPS,
            CURLOPT_FOLLOWLOCATION => false,
            CURLOPT_SSL_VERIFYPEER => true,
            CURLOPT_SSL_VERIFYHOST => 2,
            CURLOPT_CONNECTTIMEOUT => 5,
            CURLOPT_TIMEOUT => 15,
            CURLOPT_USERAGENT => 'redjeplant-server',
            CURLOPT_WRITEFUNCTION => static function ($ch, string $data) use (&$answer): int {
                $answer .= $data;
                return strlen($answer) > self::MAX_BYTES ? 0 : strlen($data);
            },
        ] + ($body === null ? [] : [CURLOPT_POSTFIELDS => $body]));
        if (!$set || curl_exec($curl) === false) {
            // Never the URL: it holds the purchase token.
            throw new GooglePlayError('Google is not reachable: ' . curl_error($curl));
        }
        return [(int) curl_getinfo($curl, CURLINFO_RESPONSE_CODE), $answer];
    }
}
