<?php
declare(strict_types=1);

/**
 * The deploy endpoint's logic. The request carries a GitHub OIDC token and, in its body, the
 * sha256 of the archive the workflow built. Which release goes live comes only from the token's
 * verified `sha` claim. The digest is trusted only after the token verifies, and it binds the
 * downloaded bytes to that authenticated workflow run, so a release asset swapped on GitHub
 * afterwards is refused.
 */
final class Hook
{
    public const MAX_ARCHIVE_BYTES = 100 * 1024 * 1024;
    private const MAX_AUTHORIZATION = 8192;
    private const MAX_BODY = 256;

    /** @var callable(string $url, string $dest): void */
    private $download;
    /** @var callable(): int */
    private $now;

    /** @param array{repo:string, expect:array, root:string, state:string} $config */
    public function __construct(
        private readonly array $config,
        private readonly Jwks $jwks,
        private readonly ReplayGuard $guard,
        private readonly Releases $releases,
        callable $download,
        callable $now,
    ) {
        $this->download = $download;
        $this->now = $now;
    }

    /** @return array{status:int, body:array} */
    public function handle(string $method, ?string $authorization, string $body): array
    {
        try {
            $sha = $this->deploy($method, $authorization, $body);
            $this->log(200, "live $sha");
            return ['status' => 200, 'body' => ['ok' => true, 'live' => $sha]];
        } catch (DeployError $e) {
            $status = $e->getCode() >= 400 && $e->getCode() < 600 ? $e->getCode() : 500;
            $this->log($status, $e->getMessage());
            return ['status' => $status, 'body' => ['ok' => false]];
        } catch (Throwable $e) {
            $this->log(500, get_class($e) . ': ' . $e->getMessage());
            return ['status' => 500, 'body' => ['ok' => false]];
        }
    }

    private function deploy(string $method, ?string $authorization, string $body): string
    {
        if ($method !== 'POST') {
            throw new DeployError('method not allowed', 405);
        }
        if (strlen($body) > self::MAX_BODY) {
            throw new DeployError('request body too large', 413);
        }
        if ($authorization === null || strlen($authorization) > self::MAX_AUTHORIZATION
            || !preg_match('/^Bearer ([A-Za-z0-9_.-]+)$/D', $authorization, $m)) {
            throw new DeployError('missing bearer token', 401);
        }
        $token = $m[1];
        $now = ($this->now)();

        $jwks = $this->jwks->get($now);
        $kid = Jwt::headerKid($token);
        if ($kid !== null && !Jwt::hasKey($jwks, $kid)) {
            $jwks = $this->jwks->refreshIfAllowed($now) ?? $jwks;
        }
        $claims = Jwt::verify($token, $jwks, $this->config['expect'], $now);
        $this->guard->claim((string) ($claims['jti'] ?? ''), $claims['exp'], $now);

        $sha = $claims['sha'] ?? null;
        if (!is_string($sha) || !preg_match('/^[0-9a-f]{40}(?:[0-9a-f]{24})?$/D', $sha)) {
            throw new DeployError('token has no valid sha', 400);
        }
        $digest = json_decode($body, true)['sha256'] ?? null;
        if (!is_string($digest) || !preg_match('/^[0-9a-f]{64}$/D', $digest)) {
            throw new DeployError('body has no valid sha256', 400);
        }

        $lock = fopen($this->config['state'] . '/lock', 'c');
        if ($lock === false) {
            throw new DeployError('cannot open lock', 500);
        }
        if (!flock($lock, LOCK_EX | LOCK_NB)) {
            fclose($lock);
            throw new DeployError('deploy in progress', 409);
        }
        try {
            if ($this->releases->current() === $sha) {
                return $sha;
            }
            if (!$this->releases->has($sha)) {
                $this->install($sha, $digest);
            }
            $this->releases->activate($sha);
            $this->releases->prune(5);
            return $sha;
        } finally {
            flock($lock, LOCK_UN);
            fclose($lock);
        }
    }

    private function install(string $sha, string $digest): void
    {
        $url = sprintf('https://github.com/%s/releases/download/site-%2$s/site-%2$s.tar.gz', $this->config['repo'], $sha);
        $archive = $this->config['state'] . "/download-$sha.tar.gz";
        try {
            ($this->download)($url, $archive);
            $actual = hash_file('sha256', $archive);
            if ($actual === false || !hash_equals($digest, $actual)) {
                throw new DeployError('archive does not match the digest the workflow built', 502);
            }
            $this->releases->install($sha, function (string $dir) use ($archive, $sha): void {
                Archive::extract($archive, $dir);
                $revision = trim((string) @file_get_contents("$dir/REVISION"));
                if (!hash_equals($sha, $revision)) {
                    throw new DeployError('archive REVISION does not match the token sha', 400);
                }
            });
        } finally {
            @unlink($archive);
        }
    }

    private function log(int $status, string $message): void
    {
        $line = sprintf("%s %d %s\n", gmdate('Y-m-d\TH:i:s\Z'), $status, str_replace(["\r", "\n"], ' ', $message));
        @file_put_contents($this->config['state'] . '/log', $line, FILE_APPEND | LOCK_EX);
    }
}
