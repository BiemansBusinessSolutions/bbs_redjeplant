<?php
// Placeholder until the web app ships (PLAN.md Phase 3). Proves the deploy route end to end.
declare(strict_types=1);

require __DIR__ . '/../src/i18n.php';
$t = rjp_texts('nl');
$e = static fn (string $key): string => htmlspecialchars($t[$key] ?? '', ENT_QUOTES | ENT_HTML5, 'UTF-8');

header('Content-Type: text/html; charset=utf-8');
header("Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
?>
<!doctype html>
<html lang="nl">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title><?= $e('title') ?></title>
<style>
  body { margin: 0; min-height: 100vh; display: grid; place-items: center; font: 1.125rem/1.5 system-ui, sans-serif; background: #f4f7f2; color: #1f3a24; }
  main { max-width: 32rem; padding: 2rem; }
  h1 { margin: 0 0 .5rem; font-size: 2rem; }
</style>
</head>
<body>
<main>
  <h1><?= $e('title') ?></h1>
  <p><?= $e('lead') ?></p>
</main>
</body>
</html>
