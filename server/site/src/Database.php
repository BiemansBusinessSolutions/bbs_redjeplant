<?php
// The MariaDB connection of the API, and its migrations (src/migrations/*.sql).
declare(strict_types=1);

final class Database
{
    private static string $secret = '';

    /** @param array<string, mixed>|null $config the contents of .deploy/database.php */
    public static function open(?array $config = null): PDO
    {
        $config ??= Config::load('database');
        $db = self::connect($config['dsn'], $config['user'], $config['password']);
        $admin = $config['admin'] ?? null;
        self::migrate($db, admin: $admin === null ? null : static fn (): PDO => self::connect($config['dsn'], $admin['user'], $admin['password']));
        self::$secret = hash('sha256', 'rjp-api|' . $config['password'], true);
        return $db;
    }

    private static function connect(string $dsn, string $user, #[SensitiveParameter] string $password): PDO
    {
        $db = new PDO($dsn, $user, $password, [
            PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
            PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
            PDO::ATTR_EMULATE_PREPARES => false,
            PDO::ATTR_TIMEOUT => 5,
        ]);
        // Moments are stored in UTC, and a value that does not fit is an error instead of being cut off.
        $db->exec("SET time_zone = '+00:00', sql_mode = 'STRICT_ALL_TABLES,NO_ENGINE_SUBSTITUTION', NAMES utf8mb4");
        return $db;
    }

    /** A key that is not in the database itself, for hashes that a copy of the database must not give away. */
    public static function secret(): string
    {
        return self::$secret;
    }

    /**
     * Runs the migrations that this database does not have yet. A release brings its own files, so the first request
     * after a deploy does this. Files are append-only, like those of the user DB, and only change tables: rows are for $db.
     * @param ?Closure(): PDO $admin connects as the account that may change tables, when that is not the one of $db
     */
    public static function migrate(PDO $db, string $dir = __DIR__ . '/migrations', ?Closure $admin = null): void
    {
        $files = array_map('basename', glob("$dir/*.sql") ?: []);
        sort($files);
        if (array_diff($files, self::applied($db)) === []) {
            return;
        }
        if ((int) $db->query("SELECT GET_LOCK('rjp_migrate', 20)")->fetchColumn() !== 1) {
            throw new ApiError(503, 'busy');
        }
        try {
            $tables = $admin === null ? $db : $admin();
            $tables->exec('CREATE TABLE IF NOT EXISTS migration (name VARCHAR(100) PRIMARY KEY, applied_at DATETIME NOT NULL) ENGINE=InnoDB DEFAULT CHARSET=ascii');
            foreach (array_diff($files, self::applied($db)) as $file) {
                foreach (self::statements((string) file_get_contents("$dir/$file")) as $sql) {
                    $tables->exec($sql);
                }
                $db->prepare('INSERT INTO migration (name, applied_at) VALUES (?, UTC_TIMESTAMP())')->execute([$file]);
            }
        } finally {
            $db->query("SELECT RELEASE_LOCK('rjp_migrate')")->fetchColumn();
        }
    }

    /** @return list<string> */
    private static function applied(PDO $db): array
    {
        try {
            return $db->query('SELECT name FROM migration')->fetchAll(PDO::FETCH_COLUMN);
        } catch (PDOException $e) {
            if ($e->getCode() === '42S02') { // no such table: a new database
                return [];
            }
            throw $e;
        }
    }

    /** One statement ends at a semicolon at the end of a line. Lines that start with -- are comments. @return list<string> */
    private static function statements(string $sql): array
    {
        $sql = preg_replace('/^--.*$/m', '', $sql) ?? '';
        return array_values(array_filter(array_map('trim', preg_split('/;[ \t]*$/m', $sql) ?: []), static fn (string $s) => $s !== ''));
    }

    /**
     * Runs $fn in a transaction. $fn may run a second time after a deadlock.
     * @template T
     * @param callable(): T $fn
     * @return T
     */
    public static function transaction(PDO $db, callable $fn): mixed
    {
        for ($attempt = 1; ; $attempt++) {
            $db->beginTransaction();
            try {
                $result = $fn();
                $db->commit();
                return $result;
            } catch (Throwable $e) {
                if ($db->inTransaction()) {
                    $db->rollBack();
                }
                $retry = $e instanceof PDOException && in_array($e->errorInfo[1] ?? 0, [1205, 1213], true);
                if (!$retry || $attempt >= 3) {
                    throw $e;
                }
            }
        }
    }

    /** A UUID as text from its 16 bytes. */
    public static function uuid(string $bytes): string
    {
        $h = bin2hex($bytes);
        return sprintf('%s-%s-%s-%s-%s', substr($h, 0, 8), substr($h, 8, 4), substr($h, 12, 4), substr($h, 16, 4), substr($h, 20));
    }

    /** A random UUIDv4 as 16 bytes. */
    public static function newUuid(): string
    {
        $b = random_bytes(16);
        $b[6] = chr((ord($b[6]) & 0x0f) | 0x40);
        $b[8] = chr((ord($b[8]) & 0x3f) | 0x80);
        return $b;
    }
}
