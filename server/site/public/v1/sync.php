<?php
// /v1/sync/…: end-to-end encrypted sync (src/Sync.php). The server only ever holds ciphertext.
declare(strict_types=1);

require __DIR__ . '/../../src/Api.php';

Api::run(static fn (string $method, string $path): ?array => Sync::handle(Database::open(), $method, $path));
