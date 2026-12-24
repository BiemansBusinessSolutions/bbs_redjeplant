# Paying for sync in the Android app

In the Android app people pay with [Google Play](https://developer.android.com/google/play/billing). On the site: [STRIPE.md](STRIPE.md). How a payment
belongs to a garden, for all of them: [sync spec §6](../shared/sync/SPEC.md).

## What happens

1. The app opens Google's payment sheet and passes the garden's `billing_ref` along.
2. Google gives the app a purchase token, and the app sends it with `POST /v1/billing/google` `{token, move}`, with the `Authorization` header of the garden.
3. The server asks Google about the token, connects the purchase to the garden and acknowledges it. The answer is `{subscription}`, as in `GET /v1/sync/garden`.

`GET /v1/billing/google` answers `{available}`: whether this server can check purchases. The app offers a new plant code only then. An answer other than 200 means that
the server has no sync at all, and then the app does not show it.

| Error | Means |
|---|---|
| `409 payment_pending` | Google does not have the money yet |
| `409 other_garden` | The purchase pays for another garden. With `move: true` it moves here; the app only sends that when the user chooses it |
| `409 has_subscription` | This garden is paid for in another way. The purchase is not acknowledged, so Google pays it back |
| `404 unknown_purchase` | Google does not know the token |
| `503 google_unavailable`, `503 not_configured` | Try again later |

- **What Google gets:** `billing_ref`, a random number. Google knows the payer; we do not ask who it is.
- **What we keep:** the purchase token, and until when it is paid.
- **No messages from Google.** Real-time notifications need Pub/Sub, a second service with access of its own. Instead the server asks again: once a day while a garden
  syncs, every 10 minutes once the paid period is over, and before a garden is deleted.
- **A purchase that we did not hear about** is kept in the app and sent at its next start. Google pays back what is not acknowledged within three days.
- **The app only connects to Google Play while the subscription is on the screen**, because the billing library reports its own use to Google.

## Setting it up

Ready since 2026-12-23: a merchant account and the 15% service fee in Play Console, and the Google Cloud project `red-je-plant` with the Android Developer API and
the service account `play-subscriptions@red-je-plant.iam.gserviceaccount.com`.

1. **Access:** in Play Console, under Users and permissions, invite the service account with *View financial data* and *Manage orders and subscriptions* for Red je plant only.
2. **Key:** in Google Cloud, make a JSON key for the service account. Put it on the server as `.deploy/google-play.json`, and
   [`google-play.example.php`](site/google-play.example.php) as `.deploy/google-play.php`. Both `chmod 600`. Until then the endpoint answers `503 not_configured`.
3. **Product:** in Play Console, a subscription with the id `sync` and the auto-renewing base plan `monthly`. This is possible after a bundle with the billing library is
   uploaded. The app shows the price that is set there.

Tests: `php server/site/tests/run.php google` and `php server/deploy/tests/run.php`.
