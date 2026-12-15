<?php
// GET /healthz: the deploy workflow polls this until it reports the commit it just deployed.
declare(strict_types=1);

header('Content-Type: application/json');
header('Cache-Control: no-store');
$revision = trim((string) @file_get_contents(__DIR__ . '/../REVISION'));
echo json_encode(['status' => 'ok', 'revision' => preg_match('/^[0-9a-f]{40}(?:[0-9a-f]{24})?$/D', $revision) ? $revision : null]), "\n";
