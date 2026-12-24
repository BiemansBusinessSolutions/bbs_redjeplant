<?php
// Connects the API to its MariaDB database and writes .deploy/database.php. On the server:
//   php ~/sites/redjeplant.nl/current/src/database-setup.php
// It takes the details from the .env file beside the folder of the site, or asks for them. It tries them, makes the
// tables, and only then writes the file. See server/SYNC.md.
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

/** The RJP_DB_ values of a .env file. @return array<string, string> */
function env(string $file): array
{
    $values = [];
    foreach (is_file($file) ? file($file, FILE_IGNORE_NEW_LINES) : [] as $line) {
        if (preg_match('/^\s*RJP_DB_([A-Z_]+)\s*=\s*(.*?)\s*$/D', $line, $m) === 1) {
            $values[$m[1]] = preg_replace('/^(["\'])(.*)\1$/Ds', '$2', $m[2]);
        }
    }
    return $values;
}

$dir = Config::dir() ?? fail('No .deploy folder above ' . __DIR__);
$envFile = dirname($dir, 2) . '/.env';
$env = env($envFile);
if ($env !== []) {
    foreach (['HOST', 'NAME', 'USER', 'PASSWORD'] as $key) {
        if (($env[$key] ?? '') === '') {
            fail("RJP_DB_$key is empty in $envFile");
        }
    }
    echo "Using $envFile\n";
}
$host = $env['HOST'] ?? ask('Host of the database');
$name = $env['NAME'] ?? ask('Name of the database');
if (preg_match('/^[A-Za-z0-9.-]+$/D', $host) !== 1 || preg_match('/^[A-Za-z0-9_-]+$/D', $name) !== 1) {
    fail('That is not a host or a name.');
}
$config = [
    'dsn' => "mysql:host=$host;dbname=$name;charset=utf8mb4",
    'user' => $env['USER'] ?? ask('User'),
    'password' => $env['PASSWORD'] ?? ask('Password', true),
];
if (($env['ADMIN_USER'] ?? '') !== '') {
    $config['admin'] = ['user' => $env['ADMIN_USER'], 'password' => $env['ADMIN_PASSWORD'] ?? ''];
}
if (is_file("$dir/database.php") && Config::load('database', $dir)['dsn'] !== $config['dsn']) {
    // Another database would be an empty one: every device would lose its garden.
    fail("$dir/database.php is for another database. Remove it first if you really want this one.");
}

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
if ($env !== []) {
    echo "The site does not read $envFile, so you can remove it.\n";
}
