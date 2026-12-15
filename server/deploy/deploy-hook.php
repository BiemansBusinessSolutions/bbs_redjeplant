<?php
// POST /deploy-hook: GitHub Actions asks the site to go live with the release built for the commit
// named in its OIDC token. Installed once by scripts/setup-deploy.sh; never part of a release.
declare(strict_types=1);

set_time_limit(180);
header('Content-Type: application/json');
header('Cache-Control: no-store');
header('X-Content-Type-Options: nosniff');

$state = __DIR__ . '/.deploy';
require_once "$state/lib/DeployError.php";
foreach (glob("$state/lib/*.php") as $file) {
    require_once $file;
}
$settings = require "$state/config.php";

// PHP-FPM may hide the Authorization header; root .htaccess passes it on as an environment variable.
$authorization = $_SERVER['HTTP_AUTHORIZATION'] ?? $_SERVER['REDIRECT_HTTP_AUTHORIZATION'] ?? null;

$hook = new Hook(
    ['repo' => $settings['repo'], 'expect' => $settings['expect'], 'root' => __DIR__, 'state' => $state],
    new Jwks("$state/jwks.json", fn (): string => Fetch::text('https://token.actions.githubusercontent.com/.well-known/jwks')),
    new ReplayGuard("$state/jti.json"),
    new Releases(__DIR__),
    fn (string $url, string $dest) => Fetch::download($url, $dest, Hook::MAX_ARCHIVE_BYTES),
    fn (): int => time(),
);
$result = $hook->handle(
    $_SERVER['REQUEST_METHOD'] ?? '',
    is_string($authorization) && $authorization !== '' ? $authorization : null,
    (string) file_get_contents('php://input', false, null, 0, 1024),
);
http_response_code($result['status']);
echo json_encode($result['body']), "\n";
