<?php
// /v1/gallery/… and /data/gallery/…: the photos of a plant and what people think of them (src/Gallery.php).
declare(strict_types=1);

require __DIR__ . '/../../src/Api.php';

Api::run(static fn (string $method, string $path): ?array => Gallery::handle($method, $path, static fn (): PDO => Database::open()));
