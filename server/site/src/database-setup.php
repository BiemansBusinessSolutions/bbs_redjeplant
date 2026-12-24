<?php
// Connects the API to its MariaDB database and writes .deploy/database.php. On the server:
//   php ~/sites/redjeplant.nl/current/src/database-setup.php
// It asks for the details of the database, tries them, makes the tables, and only then writes the file. See server/SYNC.md.
declare(strict_types=1);

if (PHP_SAPI !== 'cli') {
    http_response_code(404);
    exit;
}
require __DIR__ . '/Api.php';

function fail(string $why): never
{
    fwrite(STDERR, "$why\n");
    exit(1);
}

function ask(string $what, bool $hidden = false): string
{
    fwrite(STDERR, "$what: ");
    $hidden = $hidden && stream_isatty(STDIN);
    if ($hidden) {
        shell_exec('stty -echo');
    }
    $answer = trim((string) fgets(STDIN));
    if ($hidden) {
        shell_exec('stty echo');
        fwrite(STDERR, "\n");
    }
    return $answer !== '' ? $answer : fail('Nothing entered, so nothing changed.');
}

$dir = Config::dir() ?? fail('No .deploy folder above ' . __DIR__);
if (is_file("$dir/database.php")) {
    // Another database would be an empty one: every device would lose its garden.
    fail("$dir/database.php is there already. Remove it first if you really want another database.");
}
$host = ask('Host of the database');
$name = ask('Name of the database');
if (preg_match('/^[A-Za-z0-9.-]+$/D', $host) !== 1 || preg_match('/^[A-Za-z0-9_-]+$/D', $name) !== 1) {
    fail('That is not a host or a name.');
}
$config = ['dsn' => "mysql:host=$host;dbname=$name;charset=utf8mb4", 'user' => ask('User'), 'password' => ask('Password', true)];

try {
    $db = Database::open($config);
    $tables = count($db->query('SHOW TABLES')->fetchAll());
} catch (PDOException $e) {
    fail('The database refused: ' . $e->getMessage());
}

$file = "$dir/database.php";
$old = umask(0077);
$written = file_put_contents("$file.new", "<?php\nreturn " . var_export($config, true) . ";\n") !== false && rename("$file.new", $file);
umask($old);
if (!$written) {
    fail("Could not write $file");
}
echo "Ready: $tables tables, and $file is written.\n";
