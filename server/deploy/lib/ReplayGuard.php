<?php
declare(strict_types=1);

/** Refuses a token id (jti) that was already used, until that token has expired anyway. */
final class ReplayGuard
{
    public function __construct(private readonly string $file)
    {
    }

    public function claim(string $jti, int $exp, int $now): void
    {
        if ($jti === '' || strlen($jti) > 200) {
            throw new DeployError('token refused: bad jti', 401);
        }
        $lock = fopen($this->file . '.lock', 'c');
        if ($lock === false || !flock($lock, LOCK_EX)) {
            throw new DeployError('cannot lock replay store', 500);
        }
        try {
            $seen = JsonFile::read($this->file) ?? [];
            $seen = array_filter($seen, fn ($until) => is_int($until) && $until + Jwt::LEEWAY >= $now);
            if (isset($seen[$jti])) {
                throw new DeployError('token refused: replayed jti', 401);
            }
            $seen[$jti] = $exp;
            JsonFile::write($this->file, $seen);
        } finally {
            flock($lock, LOCK_UN);
            fclose($lock);
        }
    }
}
