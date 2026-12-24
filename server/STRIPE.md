# Paying for sync on the website

Sync costs one price a month. On the website people pay with [Stripe](https://docs.stripe.com/); in the apps through Google Play or the App
Store. How a payment belongs to a garden, for all of them: [sync spec §6](../shared/sync/SPEC.md).

Red je plant has a **Stripe account of its own**, so that payments, bank statements and notifications do not mix with other products.

## What happens

| Request (`/v1/billing/stripe/…`) | Does |
|---|---|
| `GET price` | `{amount, currency, interval, manage_url}`; amount in cents |
| `POST checkout` `{language}` | `{url}` of Stripe's payment page. `409 has_subscription` when there is one already, wherever it was bought |
| `POST refresh` | Asks Stripe for the present state: `{subscription, withdraw_until}`. For the return from the payment page |
| `POST portal` `{language}` | `{url}` of Stripe's page to stop, change the payment method and see invoices |
| `POST withdraw` | Changing your mind within 14 days: ends it now and pays everything back. `409 too_late` after that |
| `POST webhook` | Messages from Stripe |

All but `price` and `webhook` need the `Authorization` header of the garden.

- **What Stripe gets:** the garden's `billing_ref`, a random number. The payer gives their e-mail address and payment details to Stripe, not to us.
- **What we keep:** the id of the subscription, until when it is paid, and for 30 days the id of the payment page.
- **Messages are only a hint.** Each one makes the server ask Stripe for the subscription as it is now, one at a time per subscription.
- **Late payments:** sync goes on for 14 days while Stripe tries again.
- **Lost the plant code?** `manage_url` is Stripe's sign-in by e-mail; there anybody can stop paying without the code.
- **Withdrawal** is the [withdrawal function](https://www.kvk.nl/wetten-en-regels/herroepingsknop-verplicht-voor-webshops/) that online sales to consumers need
  since 19 June 2026. We pay back everything, although the law lets a seller keep the part that was used.
- **VAT:** the price includes 21% Dutch VAT, as a fixed tax rate, so that the payment page does not have to ask for an address. That is right for consumers in other EU
  countries as well, as long as those sales stay below € 10,000 a year for the whole company. Above that, turn on Stripe Tax and register for the One Stop Shop.

## Setting it up

1. Make a [restricted key](https://docs.stripe.com/keys#create-restricted-api-secret-key) in the Stripe account of Red je plant. **Write**: Charges and Refunds, Checkout Sessions, Customer
   portal, Subscriptions, Products, Prices, Tax Rates, Webhook Endpoints. **Read**: Invoices, Payment Intents.
2. On the server: `php ~/sites/redjeplant.nl/current/src/stripe-setup.php`. It asks for the key, makes the product, price, VAT rate, portal and webhook, and writes
   `.deploy/stripe.php`. Until that file exists, `/v1/billing/stripe/` answers `503 not_configured` and the site does not offer sync for sale.
3. In the Stripe dashboard, under Settings: e-mails for payments and refunds on; subscriptions are cancelled when all retries fail.

Another price: change `AMOUNT` in `stripe-setup.php`, deploy, and run it again without a key. Who pays already keeps the old price until you move them in Stripe.

Tests: `php server/site/tests/run.php stripe`.

## On the site

`apps/web/src/lib/sync/Subscribe.svelte` holds the pay button, managing and withdrawing; `pay.ts` next to it talks to the endpoints
above. `LostCode.svelte` links to Stripe's sign-in by e-mail, for who pays but no longer has the plant code. While Stripe is not set
up (503), the page says that subscribing is not possible now.
