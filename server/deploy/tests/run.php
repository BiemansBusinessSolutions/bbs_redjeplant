<?php
// Runs every *Test.php in this folder. Exit code 1 when any test fails.
declare(strict_types=1);

require __DIR__ . '/support.php';

foreach (glob(__DIR__ . '/*Test.php') as $file) {
    require $file;
}

$passed = $failed = $skipped = 0;
foreach ($GLOBALS['__tests'] as [$name, $fn]) {
    try {
        $fn();
        $passed++;
    } catch (SkipTest $e) {
        $skipped++;
        echo "SKIP $name ({$e->getMessage()})\n";
    } catch (Throwable $e) {
        $failed++;
        echo "FAIL $name\n     " . get_class($e) . ': ' . $e->getMessage() . "\n";
    }
}
echo "$passed passed, $failed failed, $skipped skipped\n";
exit($failed === 0 ? 0 : 1);
