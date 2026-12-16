<?php
// GET /v1/legal: the company's legal details from untracked server config (see src/Legal.php).
declare(strict_types=1);

require __DIR__ . '/../../src/Legal.php';

header('Content-Type: application/json');
header('X-Robots-Tag: noindex');
header('X-Content-Type-Options: nosniff');

$method = $_SERVER['REQUEST_METHOD'] ?? 'GET';
if ($method !== 'GET' && $method !== 'HEAD') {
    http_response_code(405);
    header('Allow: GET, HEAD');
    echo json_encode(['error' => 'method_not_allowed']), "\n";
    exit;
}

$result = Legal::response(Legal::load(Legal::findConfig(__DIR__)));
http_response_code($result['status']);
header($result['status'] === 200 ? 'Cache-Control: public, max-age=3600' : 'Cache-Control: no-store');
echo json_encode($result['body'], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES), "\n";
