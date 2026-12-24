<?php
// Template for <site root>/.deploy/google-play.php on the server: the key of the Google Cloud service account that may
// see and manage subscriptions in Play Console. Google gives the key as a JSON file. Put that file beside this one as
// google-play.json, or fill the two values in here. NEVER commit the real key.
declare(strict_types=1);

$key = __DIR__ . '/google-play.json';
return is_file($key) ? json_decode((string) file_get_contents($key), true) : [
    'client_email' => 'play@example.invalid',
    'private_key' => 'change-me',
];
