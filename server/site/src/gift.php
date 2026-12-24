<?php
// Gives a garden a free subscription, for testers and app reviewers. On the server, over SSH:
//   php ~/sites/redjeplant.nl/current/src/gift.php <billing_ref> <days>
// The sync screen of the app and the site shows the billing_ref as "support number". 0 days ends the gift.
declare(strict_types=1);

if (PHP_SAPI !== 'cli') {
    http_response_code(404);
    exit(1);
}
require __DIR__ . '/Api.php';

[$ref, $days] = [$argv[1] ?? '', $argv[2] ?? ''];
if ($ref === '' || preg_match('/^\d{1,4}$/D', $days) !== 1) {
    fwrite(STDERR, "usage: php gift.php <billing_ref> <days>\n");
    exit(2);
}
$until = new DateTimeImmutable("+$days days");
if (!Subscriptions::set(Database::open(), strtolower($ref), 'gift', strtolower($ref), $until, false)) {
    fwrite(STDERR, "no garden with that number\n");
    exit(1);
}
echo 'sync works until ', $until->format('Y-m-d H:i'), "\n";
