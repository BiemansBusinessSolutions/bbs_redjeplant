<?php
// Sets up the Stripe account of Red je plant and writes .deploy/stripe.php. On the server:
//   php ~/sites/redjeplant.nl/current/src/stripe-setup.php
// It asks for the restricted key without showing it. Running it again changes nothing that is there already;
// only the price is replaced when AMOUNT changed (who already pays keeps the old one). See server/STRIPE.md.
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

const AMOUNT = 200; // cents a month, VAT included
const VAT = 21;
const PRODUCT = 'redjeplant_sync';
const WEBHOOK = 'https://redjeplant.nl/v1/billing/stripe/webhook';
const EVENTS = [
    'checkout.session.completed',
    'checkout.session.async_payment_succeeded',
    'checkout.session.async_payment_failed',
    'customer.subscription.created',
    'customer.subscription.updated',
    'customer.subscription.deleted',
    'invoice.paid',
    'invoice.payment_failed',
];

$dir = Config::dir() ?? fail('No .deploy folder above ' . __DIR__);
$old = is_file("$dir/stripe.php") ? Config::load('stripe', $dir) : [];
$tty = stream_isatty(STDIN);
fwrite(STDERR, 'Stripe key (rk_…), or nothing to keep the present one: ');
if ($tty) {
    shell_exec('stty -echo');
}
$key = trim((string) fgets(STDIN));
if ($tty) {
    shell_exec('stty echo');
}
fwrite(STDERR, "\n");
$key = $key !== '' ? $key : (string) ($old['secret_key'] ?? '');
if (preg_match('/^rk_(live|test)_[A-Za-z0-9_]+$/D', $key) !== 1) {
    fail('That is not a restricted key: it starts with rk_live_ or rk_test_.');
}
$stripe = new StripeClient($key);

try {
    try {
        $stripe->get('products/' . PRODUCT);
    } catch (StripeError $e) {
        if ($e->status !== 404) {
            throw $e;
        }
        $stripe->post('products', [
            'id' => PRODUCT,
            'name' => 'Red je plant Sync',
            'tax_code' => 'txcd_10103000',
            'statement_descriptor' => 'RED JE PLANT',
            'url' => 'https://redjeplant.nl/sync',
        ]);
    }

    $price = $stripe->get('prices', ['lookup_keys' => ['sync_monthly'], 'active' => true])['data'][0] ?? null;
    if ($price === null || $price['unit_amount'] !== AMOUNT) {
        $price = $stripe->post('prices', [
            'product' => PRODUCT,
            'currency' => 'eur',
            'unit_amount' => AMOUNT,
            'recurring' => ['interval' => 'month'],
            'tax_behavior' => 'inclusive',
            'lookup_key' => 'sync_monthly',
            'transfer_lookup_key' => true,
        ]);
    }

    $ours = static fn (array $list): ?array => array_values(array_filter($list, static fn (array $o) => ($o['metadata']['app'] ?? '') === 'redjeplant'))[0] ?? null;
    $taxRate = $ours($stripe->get('tax_rates', ['active' => true, 'inclusive' => true, 'limit' => 100])['data'])
        ?? $stripe->post('tax_rates', ['display_name' => 'btw', 'percentage' => VAT, 'inclusive' => true, 'country' => 'NL', 'metadata' => ['app' => 'redjeplant']]);

    $portal = $ours($stripe->get('billing_portal/configurations', ['active' => true, 'limit' => 100])['data'])
        ?? $stripe->post('billing_portal/configurations', [
            'business_profile' => ['headline' => 'Red je plant'],
            'default_return_url' => 'https://redjeplant.nl/sync',
            'features' => [
                'customer_update' => ['enabled' => true, 'allowed_updates' => ['email']],
                'invoice_history' => ['enabled' => true],
                'payment_method_update' => ['enabled' => true],
                'subscription_cancel' => ['enabled' => true, 'mode' => 'at_period_end'],
            ],
            'login_page' => ['enabled' => true],
            'metadata' => ['app' => 'redjeplant'],
        ]);

    // Stripe shows the secret of a webhook only when it is made. Without it in our config, make a new webhook.
    $webhookSecret = (string) ($old['webhook_secret'] ?? '');
    $sameMode = str_starts_with((string) ($old['secret_key'] ?? ''), substr($key, 0, 8));
    $hooks = array_filter($stripe->get('webhook_endpoints', ['limit' => 100])['data'], static fn (array $h) => $h['url'] === WEBHOOK);
    if ($hooks === [] || $webhookSecret === '' || !$sameMode) {
        $made = $stripe->post('webhook_endpoints', ['url' => WEBHOOK, 'enabled_events' => EVENTS, 'api_version' => StripeClient::API_VERSION, 'description' => 'redjeplant.nl']);
        $webhookSecret = $made['secret'];
        foreach ($hooks as $hook) {
            $stripe->delete("webhook_endpoints/$hook[id]");
        }
    }
} catch (StripeError $e) {
    fail($e->getMessage() . ".\n" . ($e->detail === '' ? '' : "$e->detail\n") . 'Nothing was written; running this again is safe.');
}

$config = [
    'secret_key' => $key,
    'webhook_secret' => $webhookSecret,
    'price' => $price['id'],
    'tax_rate' => $taxRate['id'],
    'portal' => $portal['id'],
    'portal_login' => (string) ($portal['login_page']['url'] ?? ''),
];
$temp = "$dir/stripe.php.new";
umask(0077);
file_put_contents($temp, "<?php\n// Written by src/stripe-setup.php.\nreturn " . var_export($config, true) . ";\n");
rename($temp, "$dir/stripe.php");
echo "Ready: $config[price], " . (str_starts_with($key, 'rk_live_') ? 'live' : 'test') . " mode. Written to $dir/stripe.php.\n";
