<?php
// /v1/billing/…: what the payment providers need, one route each. The state of a subscription itself is part of
// GET /v1/sync/garden (shared/sync/SPEC.md §6).
declare(strict_types=1);

require __DIR__ . '/../../src/Api.php';

Api::run(static fn (string $method, string $path): ?array => match (true) {
    $path === '/v1/billing/google' => GoogleBilling::handle(Database::open(), $method),
    default => throw new ApiError(404, 'not_found'),
});
