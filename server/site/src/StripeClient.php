<?php
// A small client for the few Stripe API calls we make (https://docs.stripe.com/api): form-encoded
// requests, JSON answers. No SDK, like the rest of the server: nothing to install on shared hosting.
declare(strict_types=1);

require_once __DIR__ . '/StripeError.php';

final class StripeClient
{
    /** Pinned: a newer Stripe version must not change the shape of what we read. */
    public const API_VERSION = '2026-12-16.endive';
    private const BASE = 'https://api.stripe.com/v1/';

    /** @var Closure(string, string, list<string>, ?string): array{0: int, 1: string} */
    private Closure $send;

    /** @param ?Closure $send replaces the network in tests: (method, url, headers, body) => [status, body] */
    public function __construct(#[SensitiveParameter] private readonly string $secretKey, ?Closure $send = null)
    {
        $this->send = $send ?? self::curl(...);
    }

    /** @param array<string, mixed> $query */
    public function get(string $path, array $query = []): array
    {
        return $this->request('GET', $path . ($query === [] ? '' : '?' . self::encode($query)), null);
    }

    /**
     * @param array<string, mixed> $params
     * @param ?string $idempotencyKey the same key within 24 hours does the work once
     */
    public function post(string $path, array $params = [], ?string $idempotencyKey = null): array
    {
        return $this->request('POST', $path, self::encode($params), $idempotencyKey);
    }

    public function delete(string $path): array
    {
        return $this->request('DELETE', $path, null);
    }

    /** Stripe reads booleans as the words true and false. */
    private static function encode(array $params): string
    {
        array_walk_recursive($params, static function (mixed &$value): void {
            if (is_bool($value)) {
                $value = $value ? 'true' : 'false';
            }
        });
        return http_build_query($params, '', '&', PHP_QUERY_RFC3986);
    }

    private function request(string $method, string $path, ?string $body, ?string $idempotencyKey = null): array
    {
        $headers = ['Authorization: Bearer ' . $this->secretKey, 'Stripe-Version: ' . self::API_VERSION];
        if ($body !== null) {
            $headers[] = 'Content-Type: application/x-www-form-urlencoded';
        }
        if ($idempotencyKey !== null) {
            $headers[] = "Idempotency-Key: $idempotencyKey";
        }
        [$status, $answer] = ($this->send)($method, self::BASE . $path, $headers, $body);
        $data = json_decode($answer, true);
        if ($status < 200 || $status >= 300 || !is_array($data)) {
            $code = is_array($data) ? ($data['error']['code'] ?? '') : '';
            $detail = is_array($data) ? ($data['error']['message'] ?? '') : '';
            throw new StripeError($status, is_string($code) ? $code : '', is_string($detail) ? $detail : '');
        }
        return $data;
    }

    /**
     * @param list<string> $headers
     * @return array{0: int, 1: string} status 0 when Stripe could not be reached
     */
    private static function curl(string $method, string $url, array $headers, ?string $body): array
    {
        $ch = curl_init($url);
        curl_setopt_array($ch, [
            CURLOPT_CUSTOMREQUEST => $method,
            CURLOPT_HTTPHEADER => $headers,
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_FOLLOWLOCATION => false,
            CURLOPT_PROTOCOLS => CURLPROTO_HTTPS,
            CURLOPT_CONNECTTIMEOUT => 5,
            CURLOPT_TIMEOUT => 20,
        ]);
        if ($body !== null) {
            curl_setopt($ch, CURLOPT_POSTFIELDS, $body);
        }
        $answer = curl_exec($ch);
        return is_string($answer) ? [(int) curl_getinfo($ch, CURLINFO_RESPONSE_CODE), $answer] : [0, ''];
    }
}
