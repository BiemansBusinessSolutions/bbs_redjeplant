# The sync server

What it does: [`shared/sync/SPEC.md`](../shared/sync/SPEC.md). Why: [ADR 0022](../docs/adr/0022-sync-with-a-plant-code.md) and [ADR 0024](../docs/adr/0024-devices-and-reversed-qr.md). Paying: [STRIPE.md](STRIPE.md) and [GOOGLE_PLAY.md](GOOGLE_PLAY.md).

## Setting it up

Until this is done, `/v1/sync/` answers `503 not_configured`, and the site and the app do not show sync.

1. **Database:** in the Infomaniak manager, make a MariaDB database for `redjeplant.nl` with a user of its own that may read and write in it.
   A second user that may make tables is optional; without it the first one has to be allowed to do that. The API makes its own tables.
2. **Connect it:** over SSH, run `php ~/sites/redjeplant.nl/current/src/database-setup.php`. It takes these from `~/sites/redjeplant.env`, or asks for them:
   `DB_HOST`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`, and optionally `DB_ADMIN_USER` and `DB_ADMIN_PASSWORD`. It tries them, makes the tables and writes
   `.deploy/database.php`, the only file that the site reads. Run it again after changing a password.
3. **Cloudflare:** run `node scripts/cloudflare-deploy-rule.mjs redjeplant.nl` with `CF_TOKEN` set (or `scripts/setup-deploy.sh`, which does it too). Apps and payment providers cannot
   solve a bot check, so `/v1/sync/` and `/v1/billing/` skip it. Both check every request themselves.
4. **Selling it:** Stripe for the site, Google Play for the Android app. Before that, nobody can make a plant code.

To try it without paying, as soon as a plant code can be made: make one, and give its garden some days with
`php ~/sites/redjeplant.nl/current/src/gift.php <number> <days>`. The number is the one under "Abonnement" (Subscription) on the sync screen.

## Keeping it

- **Encrypted photos** are files in `.deploy/photos/`. A backup of the server has to hold those and the database.
- **After restoring a backup of the database**, run `UPDATE garden SET epoch = RANDOM_BYTES(16);`. The devices then compare everything again, and nothing gets lost.
- **What sticks around:** a garden that nobody paid for goes after 30 days, and one with a subscription that ended after 90 days.

On your own computer: `bash server/tools/dev-api.sh`. Tests: `php server/site/tests/run.php`.
