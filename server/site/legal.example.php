<?php
// Template for <site root>/.deploy/legal.php on the server (e.g. ~/sites/redjeplant.nl/.deploy/legal.php).
// Copy it there by hand and fill in the real values. NEVER commit the real values (charter §3.5).
// Served by GET /v1/legal; shown only on the About screens of the mobile apps. The address is not served: leave it out.
declare(strict_types=1);

return [
    'name' => 'Voorbeeld B.V.',            // required
    'kvk' => '00000000',                   // Chamber of Commerce number (optional)
    'vat' => 'NL000000000B00',             // VAT ID (optional)
    'email' => 'info@example.invalid',     // optional
];
