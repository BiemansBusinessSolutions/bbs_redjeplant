<?php
// The gallery of a plant: its photos, and likes and dislikes that decide their order (docs/adr/0024-plant-gallery.md).
// The photos are iNaturalist's own files, unchanged. The server fetches one when somebody first looks at it, so
// iNaturalist never sees who looks at which plant, and keeps it.
declare(strict_types=1);

final class Gallery
{
    private const SOURCE = 'https://inaturalist-open-data.s3.amazonaws.com/photos';
    private const SIZES = ['l' => 'large', 'm' => 'medium'];
    /** Large is at most 1024 px. */
    private const MAX_BYTES = 4 * 1024 * 1024;
    /** Of one address: for all photos together, and for one photo. */
    private const VOTES_A_DAY = 300;
    private const VOTES_A_PHOTO = 10;

    /** Which photos exist; scripts/fetch-plant-db.sh makes it from the signed plant DB. */
    private const LIST = __DIR__ . '/gallery.json';

    /**
     * @param callable(): PDO $db
     * @return array<string, mixed>|null null: the photo was sent
     */
    public static function handle(string $method, string $path, callable $db): ?array
    {
        if ($method === 'GET' && preg_match('~^/data/gallery/(inat-\d{1,15}-[lm]\.jpe?g)$~D', $path, $m) === 1) {
            self::send($m[1]);
            return null;
        }
        if ($method === 'GET' && preg_match('~^/v1/gallery/scores/([0-9a-f-]{36})$~D', $path, $m) === 1) {
            return ['scores' => (object) self::scores($db(), $m[1])];
        }
        if ($method === 'PUT' && preg_match('~^/v1/gallery/votes/([0-9a-f-]{36})$~D', $path, $m) === 1) {
            self::vote($db(), $m[1], Api::json(256));
            return ['stored' => true];
        }
        throw new ApiError(404, 'not_found');
    }

    /** Likes minus dislikes per photo of this plant; a photo without votes is left out. @return array<string, int> */
    private static function scores(PDO $db, string $species): array
    {
        $photos = array_keys(self::list()['photos'], $species, true);
        if ($photos === []) {
            return [];
        }
        $query = $db->prepare('SELECT photo, SUM(vote) AS score FROM photo_vote WHERE photo IN (' . implode(', ', array_fill(0, count($photos), '?')) . ') GROUP BY photo');
        $query->execute(array_map(self::bytes(...), $photos));
        $scores = [];
        foreach ($query->fetchAll() as $row) {
            $scores[Database::uuid($row['photo'])] = (int) $row['score'];
        }
        return $scores;
    }

    /** @param array<string, mixed> $body voter: the random number of this device for this photo; vote: 1, -1, or 0 to take it back */
    private static function vote(PDO $db, string $photo, array $body): void
    {
        $voter = $body['voter'] ?? null;
        $vote = $body['vote'] ?? null;
        if (!is_string($voter) || preg_match('/^[0-9a-f]{32}$/D', $voter) !== 1 || !in_array($vote, [-1, 0, 1], true)) {
            throw new ApiError(400, 'bad_request');
        }
        if (!isset(self::list()['photos'][$photo])) {
            throw new ApiError(404, 'no_photo');
        }
        RateLimit::first($db, 'clean_votes'); // Removes the counts of earlier days.
        RateLimit::hit($db, 'photo_vote', self::VOTES_A_DAY);
        RateLimit::hit($db, "photo_vote|$photo", self::VOTES_A_PHOTO);
        if ($vote === 0) {
            $db->prepare('DELETE FROM photo_vote WHERE photo = ? AND voter = ?')->execute([self::bytes($photo), hex2bin($voter)]);
            return;
        }
        $db->prepare('INSERT INTO photo_vote (photo, voter, vote) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE vote = VALUES(vote)')
            ->execute([self::bytes($photo), hex2bin($voter), $vote]);
    }

    private static function send(string $name): void
    {
        if (!in_array(preg_replace('/-m\./', '-l.', $name), self::list()['files'], true)) {
            throw new ApiError(404, 'no_photo');
        }
        $file = (Config::dir() ?? throw new ApiError(503, 'not_configured')) . "/gallery/$name";
        if (!is_file($file)) {
            self::fetch($name, $file);
        }
        header('Content-Type: image/jpeg');
        header('Content-Length: ' . filesize($file));
        header('Cache-Control: public, max-age=31536000, immutable');
        readfile($file);
    }

    /** Through a second file, so that a request that breaks off never leaves half a photo. */
    private static function fetch(string $name, string $file): void
    {
        preg_match('/^inat-(\d+)-([lm])\.(jpe?g)$/D', $name, $m);
        $data = '';
        $curl = curl_init(self::SOURCE . "/$m[1]/" . self::SIZES[$m[2]] . ".$m[3]");
        curl_setopt_array($curl, [
            CURLOPT_FOLLOWLOCATION => false,
            CURLOPT_CONNECTTIMEOUT => 5,
            CURLOPT_TIMEOUT => 20,
            CURLOPT_USERAGENT => 'redjeplant',
            CURLOPT_WRITEFUNCTION => static function ($curl, string $part) use (&$data): int {
                $data .= $part;
                return strlen($data) > self::MAX_BYTES ? 0 : strlen($part);
            },
        ]);
        $done = curl_exec($curl);
        $status = curl_getinfo($curl, CURLINFO_RESPONSE_CODE);
        $size = $done === true && $status === 200 ? @getimagesizefromstring($data) : false;
        if ($size === false || $size[2] !== IMAGETYPE_JPEG || max($size[0], $size[1]) > 1024) {
            throw new ApiError(502, 'photo_unavailable');
        }
        $folder = dirname($file);
        if (!is_dir($folder) && !@mkdir($folder, 0700, true) && !is_dir($folder)) {
            throw new RuntimeException('cannot make the gallery folder');
        }
        $new = $file . '-' . bin2hex(random_bytes(4));
        if (@file_put_contents($new, $data) !== strlen($data) || !@rename($new, $file)) {
            @unlink($new);
            throw new RuntimeException('cannot store the photo');
        }
    }

    /** @return array{photos: array<string, string>, files: list<string>} photo id to plant id, and the names of the large files */
    private static function list(): array
    {
        static $list = null;
        $list ??= json_decode((string) @file_get_contents(self::LIST), true);
        return is_array($list) ? $list : ['photos' => [], 'files' => []];
    }

    private static function bytes(string $uuid): string
    {
        return (string) hex2bin(str_replace('-', '', $uuid));
    }
}
