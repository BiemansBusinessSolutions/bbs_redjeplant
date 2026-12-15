<?php

declare(strict_types=1);

/**
 * Infrastructure diagnostic for the hosting environment (CLI only).
 *
 * Prints one JSON object describing the PHP version, required extensions,
 * the OpenSSL version and Argon2id support. Never place this file in a web root.
 */

if (PHP_SAPI !== 'cli') {
    http_response_code(404);
    exit(1);
}

$extensions = [];
foreach (['sodium', 'pdo_mysql', 'mbstring', 'intl', 'openssl', 'curl'] as $name) {
    $extensions[$name] = extension_loaded($name);
}

echo json_encode(
    [
        'php_version' => PHP_VERSION,
        'extensions' => $extensions,
        'openssl_version' => defined('OPENSSL_VERSION_TEXT') ? OPENSSL_VERSION_TEXT : null,
        'argon2id' => defined('PASSWORD_ARGON2ID'),
    ],
    JSON_PRETTY_PRINT | JSON_UNESCAPED_SLASHES
), PHP_EOL;
