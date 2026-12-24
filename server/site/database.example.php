<?php
// Template for <site root>/.deploy/database.php on the server. Copy it there by hand and fill in the real values.
// NEVER commit the real values. The API makes its tables itself (src/migrations). Encrypted photos go in
// .deploy/photos/, which it makes itself too.
declare(strict_types=1);

return [
    'dsn' => 'mysql:host=example.invalid;dbname=redjeplant;charset=utf8mb4',
    'user' => 'redjeplant',
    'password' => 'change-me',
];
