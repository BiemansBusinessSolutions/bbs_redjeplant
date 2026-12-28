# ADR 0022: Sync with a plant code instead of an account

- **Status:** accepted
- **Date:** 2026-12-23

Bas asked for a sync that shows the same plants on several devices and brings them back on a new one, that collects no
data it does not need, and that is easier than the sync chain of Brave. He left the choice between a chain, a string of plants and accounts open.

## Decision
- **No accounts.** No e-mail address, passkey, password or session. A garden is opened with a plant code: twelve plant names. This replaces
  the accounts, passphrase and recovery key of the first design (SECURITY.md §4 and §5, 2026-12-15).
- **One secret does everything.** The keys, and the id and secret for the server, all come from the code. There is no second thing
  to lose, and nothing on the server to guess at.
- **A new device scans a QR code** or opens the link in it. Typing the names is for when there is no other device left.
- **Botanical names** are the same in all languages. The first four letters of each are unique, so an app can finish the word.
- **The server** keeps ciphertext, sizes, times and the state of the subscription. Payment providers only get a random number, `billing_ref`.
- The protocol is in [`shared/sync/SPEC.md`](../../shared/sync/SPEC.md).

## How strong the code is
Twelve of 1024 names is 120 bits: 112 random ones and 8 that find typing errors. Guessing 112 bits is out of reach, also for somebody with a copy
of the database, and Argon2id makes each guess cost 64 MiB and a noticeable time. That also holds against a quantum computer: Grover's algorithm would need about
2^56 runs of Argon2id one after the other. The keys themselves have 256 bits.

## Libraries
[ADR 0004](0004-crypto-libsodium-symmetric.md) chose libsodium everywhere. Its algorithms stay, but the web and Android get another implementation:

| | Library | Why |
|---|---|---|
| Web | [noble](https://paulmillr.com/noble/) ciphers and hashes | Audited, no WebAssembly, and about 20 kB where libsodium.js is hundreds. Every visitor's offline copy of the site would hold it |
| Android | Bouncy Castle | Already in the app for the plant data signature. No native code to ship per processor. It has no XChaCha20, so the step from ChaCha20 to that (HChaCha20, one block function) is in our own code, checked by the vectors |
| iOS | swift-sodium | As before |

The vectors in `shared/conformance/sync/crypto.json` are made with libsodium itself (PHP's), so a difference shows up in CI.

## Alternatives considered
- **Accounts with a passkey or e-mail code, and a passphrase** (the first design): familiar, and access can be taken back per device. But it stores e-mail addresses, needs mail
  to be sent, and still leaves people with a passphrase that nobody can restore.
- **A chain as in Brave:** the same idea with 25 English words and a code that expires every day.
- **Words from daily life in Dutch:** easier to read out, but every language needs a list, and a code written down in one app has to work in another.
- **iCloud or Google Drive:** no server to pay for, but nothing between an iPhone and a browser or an Android phone.

## Consequences
- Whoever sees the code can read and change the plants. After a lost phone, the user makes a new code, and the subscription moves along (SPEC §7). Since [ADR 0024](0024-devices-and-reversed-qr.md) a device can
  also be removed, which stops the app on it but not somebody who saw the code.
- A lost code with no device left cannot be restored, not by us either. The app says so when it shows the code.
- We cannot send a reminder before old data is deleted (ADR 0010), because we have no address. The app shows it.
- All of a deleted row stays as a small encrypted tombstone, so a device that was away for years never brings something back. There is no
  90-day limit and no `410 Gone` as in the first design.
- Of two changes to the same plant on two devices without a connection, only the later one stays.
