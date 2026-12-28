# Sync

How the plants on one device reach the others. Every app follows this document, and passes the vectors in
[`shared/conformance/sync/`](../conformance/sync/). Why it is made like this: [ADR 0022](../../docs/adr/0022-sync-with-a-plant-code.md).
Threats and keys in context: [SECURITY.md §5](../../docs/architecture/SECURITY.md).

A **garden** is one set of plants that syncs. There are no accounts. Whoever has the garden's **plant code**, twelve
plant names, can open it. Everything is encrypted on the device with a key from that code. The server never gets the code or
the key, so nobody can restore a lost code. As long as one device still syncs, that device can show it.

## 1. The plant code

- [`plants.txt`](plants.txt) holds 1024 plant names in alphabetical order, the first with number 0. They are the botanical names
  of genera, so they are the same in every language. No two start with the same four letters, or differ in one letter only.
  **Never change this file**: a code would open another garden.
- A code is 15 bytes: 14 random bytes, then the first byte of their SHA-256. Read these 120 bits from the front, 10 at a time. Each group is the
  number of a name.
- **Written**: `Monstera Tulipa Acer …`, twelve names with a space between them.
- **Read**: case, accents, digits and punctuation do not matter, and neither does what separates the names. Per name, the first four letters are enough;
  further letters must match the name so far as they go. Then the last byte is checked. Tell the user apart: a name that is not in the list (which one), too few or
  too many names, and a check that fails (a name is wrong or the order is).
- **As a link**, also in a QR code: `https://redjeplant.nl/sync#` and the names in lower case with `-` between them. What
  follows `#` is not sent to a server. An app takes it out of the address at once.

## 2. Keys

All of this is libsodium, or gives the same bytes ([ADR 0022](../../docs/adr/0022-sync-with-a-plant-code.md) names the libraries).

| Name | How | Length |
|------|-----|--------|
| `root` | Argon2id 1.3 of the 14 random bytes; salt: the 16 ASCII bytes `redjeplant-sync1`; t = 3, m = 64 MiB, p = 1 | 32 |
| `garden_id` | `crypto_kdf(root, id 1, "rjp_sync")` | 16 |
| `secret` | `crypto_kdf(root, id 2, "rjp_sync")` | 32 |
| `record_key` | `crypto_kdf(root, id 3, "rjp_sync")` | 32 |
| `name_key` | `crypto_kdf(root, id 4, "rjp_sync")` | 32 |
| `photo_key` | `crypto_kdf(root, id 5, "rjp_sync")` | 32 |

`crypto_kdf(key, id, ctx)` is keyed BLAKE2b of nothing, with the id as an 8-byte little-endian salt (padded with zeros to 16 bytes) and the context
as its personalisation (likewise). The salt of Argon2id is fixed because the code alone must be enough. That is safe
here: the code is not a password somebody made up, but 112 random bits.

A device keeps the 14 bytes and `root`, in the best place its platform has for a secret, and never where a backup of the device takes it along.

## 3. What is encrypted

- **Name on the server** of a record: 16 bytes of keyed BLAKE2b (`crypto_generichash`) with `name_key` over the ASCII text of its id. Of a photo: the same over
  `photo:` and its id. The ids themselves hold the time at which a record was made, so the server would learn when somebody waters.
- **Format 1**: the byte `0x01`, 24 random bytes (the nonce), and the result of XChaCha20-Poly1305 (IETF) with its 16-byte tag at the end. An app refuses another first byte.
- **Associated data** of a record: `rjp-rec-v1`, its 16-byte name, and its version as 4 bytes, big-endian. Of a photo: `rjp-pic-v1` and its name. A record
  can therefore not be put in the place of another one, or of an older version of itself.
- **A record** (with `record_key`) is JSON in UTF-8: `{"table":"plant","row":{…}}`, followed by spaces up to the next multiple of 256 bytes, so that its size says little.
  `table` is `plant`, `care_event`, `reminder`, `photo` or `observation`. `row` has the columns and values of the [user DB](../user-db/README.md#rows-from-another-device), deleted rows
  included.
- **A photo** (with `photo_key`) is the JPEG as it is.

## 4. Requests

`https://redjeplant.nl/v1/sync/…`, JSON, with `Authorization: Bearer rjp1.<garden_id>.<secret>.<device_id>` (lower-case hex). The server stores only the SHA-256 of
the secret. Apps from before the list of devices (§9) leave out the last part, and stay welcome. Binary data in JSON is standard base64 with padding. An error is `{"error": "<code>"}`.

| Request | Does |
|---------|------|
| `PUT garden` | Makes the garden, or finds it. Do this when somebody starts, before they pay |
| `GET garden` | `{epoch, billing_ref, seq, records, photo_bytes, photo_bytes_max, subscription, devices: [{id, data}]}` |
| `DELETE garden` | Deletes everything. `409 subscription_renews`: stop the subscription first |
| `POST garden/take-over` | `{"from": "<rjp1 token of the old garden>"}`: gives this garden the subscription of the old one (§7) |
| `GET records?epoch=…&since=<seq>` | `{epoch, next, more, records: [{id, version, data}]}`: what changed after `since`; go on from `next` while `more` |
| `POST records` | `{epoch, records: [{id, base, data}]}`, at most 200 and 4 MiB of data; gives `{epoch, results: [{id, ok, version}]}` |
| `PUT` / `GET` / `DELETE photos/<name>` | One encrypted photo, as `application/octet-stream` |
| `PUT device` | `{data}`: what this device tells the others about itself (§9) |
| `DELETE devices/<id>` | Shuts out another device; the own id only leaves the list (§9) |
| `PUT pair/<pair_id>` | `{data}`: the sealed code for a new device (§10). `409 answered`: somebody was first |
| `GET pair/<pair_id>` | `{data}`, `null` as long as there is no answer. Without `Authorization` |

`base` is the version this device last saw, 0 for a new record. The record is encrypted as version `base + 1`. When the server has another version, `ok` is `false`
and nothing changed; pull, merge, and try again.

| Error | Means |
|-------|-------|
| `401 unknown_garden` | No garden with this code (any more) |
| `401 device_removed` | Somebody removed this device (§9) |
| `402 subscription_required` | Storing needs an active subscription. Reading and deleting do not |
| `409 start_over` | The server has another history than this device knows: forget all versions, pull from 0, and push what is newer here |
| `413 full` | 1 GiB of photos or 200,000 records |
| `429 try_tomorrow` | Too many new gardens from one address |
| `503` | Not set up, or busy |

`epoch` changes when the history of the server does. **Whoever puts back a backup of the server's database gives every garden a new epoch**, with
`UPDATE garden SET epoch = RANDOM_BYTES(16);`, or devices miss changes that were made after the backup.

## 5. What a device does

Bookkeeping is in the user DB, never synced itself: `sync_meta` per record (the version on the server, and the `hlc` it had there), `sync_held`
(below), and the settings `sync_epoch` and `sync_since`. A row **has to be pushed** when it has no `sync_meta`, or when its `hlc` is not `synced_hlc`. No other
code has to know about sync.

One round, never two at the same time:
1. **Pull** from `sync_since` until there is no `more`. Every page is applied and `sync_since` moved in one transaction.
2. **Push** the rows that have to be. For a photo that is not deleted, first store its picture, and after the push of a deleted photo delete its picture. When a record was not `ok`, start again at 1, at most five times.
3. **Get the pictures** that rows came without. A photo without its picture is not shown yet.

A round runs when the app opens or comes back, a few seconds after a change, when the connection returns, and before reminders are shown. After an error of the network or the server: later again, without
bothering the user.

**Applying a record.** Decrypt it, and check the row ([the rules](../user-db/README.md#rows-from-another-device)). What cannot be decrypted is an error in the round. A version lower than the one known is skipped.
- Not known here: insert it. Known: the larger `hlc` wins and replaces the whole row; the smaller loses. Either way, remember the version, and as
  `synced_hlc` the `hlc` that is *on the server*. If the row here won, it is then pushed by itself.
- **The answer to a push got lost.** The pull then brings the row that is here, with the same `hlc`. For a deleted photo, leave `synced_hlc` empty: it is pushed once
  more, and its picture gets deleted after all.
- **From a newer app.** Columns this app does not know are kept in `sync_meta.extra` and go along with the next push of that row. A table or a value it does not know: the
  whole record is kept in `sync_held`, and tried again after an update of the app.
- **Too early.** A row whose plant is not here yet goes to `sync_held` too, and is tried at the end of the pull.

**After a pull that changed something**, in the same transaction, for the plants concerned:
- A plant has at most one live reminder per kind and one live photo. When there are more, the one with the largest `hlc` stays and the others are deleted. All devices choose the same.
- A live photo of a deleted plant is deleted.
- `next_due_at` is computed again for reminders with an event that counts. Without such an event it stays, or two devices would keep changing each other's date.
- The clock moves above the largest `hlc` that came in.

## 6. Subscriptions

The first contact between a garden and a payment. The payment code of Stripe, Google Play and the App Store builds on this.

- On `PUT garden` the server gives the garden a random UUID, `billing_ref`. It is the **only** thing a payment provider gets: `client_reference_id` and
  the metadata of the subscription at Stripe, `obfuscatedExternalAccountId` at Google, `appAccountToken` at Apple. Never the garden id or the code.
- After a payment or a notification, the server asks the provider for the present state, and calls
  `Subscriptions::set($db, $billingRef, $provider, $externalId, $accessUntil, $renews)`. `accessUntil` is the end of the paid period plus any days of grace. Repeating a call is harmless.
- Endpoints for payments use the same `Authorization` header: `Garden::authenticate($db)` gives the garden with its `billing_ref`.
- The apps see `subscription: {state, provider, until, renews, kept_until}`. `state` is `active`, `lapsed` (the data can still be read until `kept_until`, 90 days after the end) or `none`. One subscription
  counts on every device with the code, wherever it was bought. Before offering one, an app asks `GET garden`, so that nobody pays twice.
- `gift` is a provider for testers and reviewers of the stores: `php src/gift.php <billing_ref> <days>` on the server.

## 7. A new code

For when somebody else saw the code, or could have: removing a device (§9) does not take back what a person knows. The garden moves:
1. Do a full round with the old code.
2. Make a new code, let the user keep it, `PUT garden`, and `garden/take-over` with the token of the old one.
3. Remember the old token as `sync_old`, forget all `sync_meta`, `sync_epoch` and `sync_since`, and push everything with the new code.
4. When all of that is stored: `DELETE garden` with the old token, and forget it.

The other devices then get `401 unknown_garden`, keep their plants, and ask for the new code.

## 8. Stopping

Stopping on a device takes it off the list (§9) if there is a connection, removes the code, `root`, `sync_meta`, `sync_held` and the sync settings from it, and leaves its plants. The garden stays for the other devices. Deleting the
garden is a separate choice.

## 9. Devices

So that somebody can see what syncs, and shut out a phone that is gone. Why: [ADR 0025](../../docs/adr/0025-devices-and-reversed-qr.md).

- **`device_id`** is 16 random bytes, made when a device starts or connects, or finds that it has none yet. It is kept in the setting `sync_device`, stays the same
  with a new code (§7), and is thrown away when the device stops or is removed.
- **What the others see** is `data`: format 1 (§3) with `record_key` and as associated data `rjp-dev-v1` and the 16-byte `device_id`. Inside is JSON, followed by spaces up to
  256 bytes: `{"name":"Pixel 8","app":"android","seen":"2026-12-29"}`. `name` has at most 60 characters, `app` is `web`, `android` or `ios`,
  and `seen` is the local date. The server learns no names.
- **Writing it:** after `GET garden`, when this device is not in `devices`, or `seen` or `name` there is not right any more. So at most about once a day.
- **Showing it:** this device first, then the one that was seen last. What cannot be decrypted is shown as a device without a name, so that it can be removed.
- **Removing one** makes the server answer `401 device_removed` to its id from then on. That app deletes the code, the keys and the bookkeeping of sync, keeps its plants, and
  says what happened. It can connect again with the code, under a new id.

This holds back the app on that device, not a person. Who read the code there, or takes it out of the app before the app hears of it, can connect with it. The apps say so where a device is
removed, and point to a new code (§7).

## 10. Connecting with a QR code of the new device

The new device shows a QR code and one that syncs scans it. The code of the garden then goes the other way, through the server, sealed for the new device.

1. The new device makes an X25519 key pair (`crypto_box_keypair`) and shows `https://redjeplant.nl/sync#pair.<public key>`, in base64url without padding: 43 characters.
   The key pair stays in memory only.
2. `pair_id` is 16 bytes of BLAKE2b (`crypto_generichash`) over `rjp-pair-v1` and the public key. The new device asks `GET pair/<pair_id>` every few seconds while the QR code is in view, for at most a quarter of an hour.
3. The device that scans or opens this shows what is about to happen, and **waits for a tap**. Both devices show the same two plant names: the first 20 bits of the SHA-256 of the
   public key, 10 for each name of `plants.txt`. They tell the user that the right screen was scanned, and not a link from somebody else.
4. It makes a key pair for this once, and stores `0x01 ‖ epk ‖ nonce ‖ box` (87 bytes) with `PUT pair/<pair_id>`. `epk` is its 32-byte public key, `nonce` 24 random bytes. `box` is XChaCha20-Poly1305 of the
   14 random bytes of the plant code, with as associated data `rjp-pair-v1` and `pair_id`. The key is 32 bytes of BLAKE2b with as key the shared secret (`crypto_scalarmult`), over
   `rjp-pair-v1 ‖ epk ‖ public key`. A shared secret of only zeros is refused.
5. The new device opens it, and connects as if the code had been typed. If it has plants already, it asks first.

An answer waits for 10 minutes, and a garden has one at a time. The server never sees the public key of the new device, only `pair_id`.
