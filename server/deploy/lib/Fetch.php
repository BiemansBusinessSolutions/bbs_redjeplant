<?php
declare(strict_types=1);

/**
 * Downloads over HTTPS from GitHub only. Redirects are followed by hand, at most five, and every
 * hop must again be an allowed GitHub URL; the size limit is enforced while streaming.
 */
final class Fetch
{
    public const MAX_REDIRECTS = 5;

    public static function isAllowedUrl(string $url): bool
    {
        $parts = parse_url($url);
        if (!is_array($parts) || ($parts['scheme'] ?? '') !== 'https' || !isset($parts['host'])) {
            return false;
        }
        if (isset($parts['user']) || isset($parts['pass']) || (isset($parts['port']) && $parts['port'] !== 443)) {
            return false;
        }
        $host = strtolower($parts['host']);
        return $host === 'github.com' || str_ends_with($host, '.githubusercontent.com');
    }

    /** The absolute URL a Location header points to, or null when it may not be followed. */
    public static function resolveLocation(string $base, string $location): ?string
    {
        if (str_starts_with($location, '//')) {
            return null;
        }
        if (str_starts_with($location, '/')) {
            $parts = parse_url($base);
            $location = 'https://' . $parts['host'] . $location;
        }
        return self::isAllowedUrl($location) ? $location : null;
    }

    /** Downloads $url to $dest (created or replaced). Throws DeployError(502) on any failure. */
    public static function download(string $url, string $dest, int $maxBytes): void
    {
        for ($hop = 0; $hop <= self::MAX_REDIRECTS; $hop++) {
            if (!self::isAllowedUrl($url)) {
                throw new DeployError("refused URL: $url", 502);
            }
            [$status, $location] = self::request($url, $dest, $maxBytes);
            if ($status >= 300 && $status < 400) {
                $next = $location === null ? null : self::resolveLocation($url, $location);
                if ($next === null) {
                    throw new DeployError("refused redirect from $url", 502);
                }
                $url = $next;
                continue;
            }
            if ($status !== 200) {
                @unlink($dest);
                throw new DeployError("HTTP $status for $url", 502);
            }
            return;
        }
        throw new DeployError('too many redirects', 502);
    }

    /** Fetches a small text resource (the JWKS) into memory. */
    public static function text(string $url, int $maxBytes = 256 * 1024): string
    {
        $tmp = tempnam(sys_get_temp_dir(), 'rjp');
        try {
            self::download($url, $tmp, $maxBytes);
            return (string) file_get_contents($tmp);
        } finally {
            @unlink($tmp);
        }
    }


    /**
     * The curl options for every request. HTTPS only: CURLOPT_PROTOCOLS_STR needs libcurl 7.85+,
     * and Infomaniak ships 7.74, so the older bitmask option is used where the new one is missing.
     */
    public static function curlOptions(callable $onHeader, callable $onWrite): array
    {
        $protocols = defined('CURLOPT_PROTOCOLS_STR') && version_compare(curl_version()['version'], '7.85.0', '>=')
            ? [CURLOPT_PROTOCOLS_STR => 'https']
            : [CURLOPT_PROTOCOLS => CURLPROTO_HTTPS];
        return $protocols + [
            CURLOPT_FOLLOWLOCATION => false,
            CURLOPT_SSL_VERIFYPEER => true,
            CURLOPT_SSL_VERIFYHOST => 2,
            CURLOPT_CONNECTTIMEOUT => 10,
            CURLOPT_TIMEOUT => 120,
            CURLOPT_USERAGENT => 'redjeplant-deploy-hook',
            CURLOPT_HEADERFUNCTION => $onHeader,
            CURLOPT_WRITEFUNCTION => $onWrite,
        ];
    }

    /** @return array{0:int,1:?string} status and Location header */
    private static function request(string $url, string $dest, int $maxBytes): array
    {
        $out = fopen($dest, 'wb');
        if ($out === false) {
            throw new DeployError("cannot write $dest", 500);
        }
        $received = 0;
        $location = null;
        $curl = curl_init($url);
        $options = self::curlOptions(
            function ($ch, string $line) use (&$location): int {
                if (stripos($line, 'location:') === 0) {
                    $location = trim(substr($line, 9));
                }
                return strlen($line);
            },
            function ($ch, string $data) use ($out, &$received, $maxBytes): int {
                $received += strlen($data);
                if ($received > $maxBytes) {
                    return 0; // aborts the transfer
                }
                return (int) fwrite($out, $data);
            },
        );
        if (!curl_setopt_array($curl, $options)) {
            fclose($out);
            throw new DeployError('curl refused an option: ' . curl_error($curl), 500);
        }
        $ok = curl_exec($curl);
        $status = (int) curl_getinfo($curl, CURLINFO_RESPONSE_CODE);
        $error = curl_error($curl);
        fclose($out);
        if ($received > $maxBytes) {
            @unlink($dest);
            throw new DeployError("download larger than $maxBytes bytes", 502);
        }
        if ($ok === false) {
            @unlink($dest);
            throw new DeployError("download failed: $error", 502);
        }
        return [$status, $location];
    }
}
