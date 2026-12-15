#!/usr/bin/env bash
# Runs the deploy hook's PHP tests. On Windows (PHP from winget, no php.ini) it loads the
# extensions the tests need; elsewhere the plain `php` is used as is.
set -euo pipefail
cd "$(dirname "$0")/.."

args=()
if ! php -m | grep -qi '^openssl$'; then
  phpdir=$(dirname "$(command -v php)")
  args+=(-d "extension_dir=$phpdir/ext" -d extension=openssl -d extension=curl)
  if [ -f "$phpdir/extras/ssl/openssl.cnf" ]; then
    export OPENSSL_CONF="$phpdir/extras/ssl/openssl.cnf"
  fi
fi
exec php "${args[@]}" server/deploy/tests/run.php
