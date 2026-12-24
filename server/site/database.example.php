<?php
// Template for <site root>/.deploy/database.php on the server. Usually
// src/database-setup.php writes it for you.
// NEVER commit the real values. The API makes its tables itself (src/migrations). Encrypted photos go in
// .deploy/photos/, which it makes itself too.
declare(strict_types=1);

return [
    'dsn' => 'mysql:host=example.invalid;dbname=redjeplant;charset=utf8mb4',
    'user' => 'redjeplant',
    'password' => 'change-me',
    // Optional: an account that is only used to make and change tables. Without it, the one above does that too.
    'admin' => ['user' => 'redjeplant_admin', 'password' => 'change-me'],
];
