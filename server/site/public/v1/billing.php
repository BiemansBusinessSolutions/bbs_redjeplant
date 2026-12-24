<?php
// /v1/billing/…: paying for sync. Every provider has its own part of the path.
declare(strict_types=1);

require __DIR__ . '/../../src/Api.php';

Api::run(static fn (string $method, string $path): ?array => match (true) {
    str_starts_with($path, '/v1/billing/stripe/') => StripeBilling::handle(Database::open(), $method, $path),
    $path === '/v1/billing/google' => GoogleBilling::handle(Database::open(), $method),
    default => throw new ApiError(404, 'not_found'),
});
