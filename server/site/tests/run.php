<?php
// Tests of the sync API over HTTP, against a real MariaDB (server/tools/dev-api.sh):
//   php server/site/tests/run.php
// RJP_DB_DSN, RJP_DB_USER and RJP_DB_PASSWORD name an empty database; every table in it is dropped first.
declare(strict_types=1);

require __DIR__ . '/../../deploy/tests/support.php';
require __DIR__ . '/../src/Api.php';
require __DIR__ . '/support.php';

foreach (glob(__DIR__ . '/*Test.php') as $file) {
    require $file;
}
startApi();
$only = $argv[1] ?? '';
$passed = $failed = 0;
foreach ($GLOBALS['__tests'] as [$name, $fn]) {
    if ($only !== '' && !str_contains($name, $only)) {
        continue;
    }
    try {
        $fn();
        $passed++;
    } catch (Throwable $e) {
        $failed++;
        echo "FAIL $name\n     " . get_class($e) . ': ' . $e->getMessage() . ' (' . basename($e->getFile()) . ':' . $e->getLine() . ")\n";
    }
}
echo "$passed passed, $failed failed\n";
exit($failed === 0 ? 0 : 1);
