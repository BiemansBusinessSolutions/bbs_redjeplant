<?php
// The routes of /v1/sync/ (shared/sync/SPEC.md, Requests).
declare(strict_types=1);

final class Sync
{
    /** @return array<string, mixed>|null null: the body was sent already */
    public static function handle(PDO $db, string $method, string $path): ?array
    {
        $route = "$method $path";
        if ($route === 'PUT /v1/sync/garden') {
            Garden::cleanUp($db);
            return Garden::describe($db, Garden::create($db));
        }
        $pair = preg_match('~^/v1/sync/pair/([0-9a-f]{32})$~D', $path, $m) === 1 ? (string) hex2bin($m[1]) : null;
        if ($pair !== null && $method === 'GET') {
            return ['data' => Pairing::get($db, $pair)]; // The new device has no garden yet.
        }
        $garden = Garden::authenticate($db);
        if ($pair !== null && $method === 'PUT') {
            Pairing::put($db, $garden, $pair, Api::json(1024)['data'] ?? null);
            return ['stored' => true];
        }
        if ($method === 'DELETE' && preg_match('~^/v1/sync/devices/([0-9a-f]{32})$~D', $path, $m) === 1) {
            Devices::remove($db, $garden, (string) hex2bin($m[1]));
            return ['devices' => Devices::of($db, $garden['id'])];
        }
        if (preg_match('~^/v1/sync/photos/([0-9a-f]{32})$~D', $path, $m) === 1) {
            return self::photo($db, $garden, $method, (string) hex2bin($m[1]));
        }
        switch ($route) {
            case 'GET /v1/sync/garden':
                GoogleBilling::refresh($db, $garden['id']);
                return Garden::describe($db, $garden);
            case 'DELETE /v1/sync/garden':
                GoogleBilling::refresh($db, $garden['id'], now: true); // It may just have been cancelled in the Play Store.
                Garden::delete($db, $garden);
                return ['deleted' => true];
            case 'PUT /v1/sync/device':
                Devices::put($db, $garden, Api::json(4096)['data'] ?? null);
                return ['devices' => Devices::of($db, $garden['id'])];
            case 'POST /v1/sync/garden/take-over':
                Garden::takeOver($db, $garden, (string) (Api::json(1024)['from'] ?? ''));
                return Garden::describe($db, Garden::authenticate($db));
            case 'GET /v1/sync/records':
                $since = $_GET['since'] ?? '0';
                if (!is_string($since) || preg_match('/^\d{1,15}$/D', $since) !== 1) {
                    throw new ApiError(400, 'bad_request');
                }
                self::sameEpoch($garden, $_GET['epoch'] ?? null);
                if ((int) $since > $garden['seq']) {
                    throw new ApiError(409, 'start_over'); // The server went back in time, for example to a backup.
                }
                return Records::since($db, $garden, (int) $since);
            case 'POST /v1/sync/records':
                Garden::cleanUp($db);
                GoogleBilling::refresh($db, $garden['id']);
                Subscriptions::required($db, $garden['id']);
                // In base64, records take a third more room, and each has some JSON around it.
                $body = Api::json(intdiv(Records::MAX_PUSH_BYTES * 4, 3) + Records::MAX_PUSH * 100);
                self::sameEpoch($garden, $body['epoch'] ?? null);
                return Records::push($db, $garden, $body['records'] ?? null);
            default:
                throw new ApiError(405, 'method_not_allowed');
        }
    }

    /** @return array<string, mixed>|null */
    private static function photo(PDO $db, array $garden, string $method, string $id): ?array
    {
        switch ($method) {
            case 'GET':
                $file = Photos::get($db, $garden, $id);
                header('Content-Type: application/octet-stream');
                header('Content-Length: ' . filesize($file));
                readfile($file);
                return null;
            case 'PUT':
                Subscriptions::required($db, $garden['id']);
                Photos::put($db, $garden, $id, Api::body(Photos::MAX_SIZE));
                return ['stored' => true];
            case 'DELETE':
                Photos::delete($db, $garden, $id);
                return ['deleted' => true];
            default:
                throw new ApiError(405, 'method_not_allowed');
        }
    }

    private static function sameEpoch(array $garden, mixed $epoch): void
    {
        if ($epoch !== $garden['epoch']) {
            throw new ApiError(409, 'start_over');
        }
    }
}
