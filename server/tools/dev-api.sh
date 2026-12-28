#!/usr/bin/env bash
# Runs the API on this computer, for tests and for working on the apps:
#   bash server/tools/dev-api.sh [port]           # default 8787
# Needs a MariaDB where RJP_DB_DSN / RJP_DB_USER / RJP_DB_PASSWORD may do anything in an empty database (defaults below).
# The site root is a temporary folder with the layout of the server: .deploy/ beside a release. It is removed at the end.
# RJP_GALLERY names the gallery.json that scripts/fetch-plant-db.sh wrote; without it there are no gallery photos.
# With RJP_API_ROOT the folder is that one, and it stays.
set -euo pipefail
port=${1:-8787}
here=$(cd "$(dirname "$0")/.." && pwd)
root=${RJP_API_ROOT:-$(mktemp -d)}
[ -n "${RJP_API_ROOT:-}" ] || trap 'rm -rf "$root"' EXIT
mkdir -p "$root/.deploy" "$root/release"
cp -R "$here/site/public" "$here/site/src" "$root/release/"
[ -z "${RJP_GALLERY:-}" ] || cp "$RJP_GALLERY" "$root/release/src/gallery.json"
cat > "$root/.deploy/database.php" <<PHP
<?php return ['dsn' => '${RJP_DB_DSN:-mysql:host=127.0.0.1;dbname=rjp_test;charset=utf8mb4}', 'user' => '${RJP_DB_USER:-rjp}', 'password' => '${RJP_DB_PASSWORD:-rjp}'];
PHP
# What .htaccess does on the server.
cat > "$root/router.php" <<'PHP'
<?php
$path = parse_url($_SERVER['REQUEST_URI'], PHP_URL_PATH);
$path = preg_replace('~^/data/gallery/~', '/v1/gallery/file/', $path);
if (preg_match('~^/v1/([a-z]+)(/|$)~', $path, $m) && is_file(__DIR__ . "/release/public/v1/$m[1].php")) {
    require __DIR__ . "/release/public/v1/$m[1].php";
} else {
    http_response_code(404);
}
PHP
echo "API on http://127.0.0.1:$port, site root $root" >&2
PHP_CLI_SERVER_WORKERS=4 php -d variables_order=EGPCS -S "127.0.0.1:$port" "$root/router.php"
