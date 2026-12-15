# 0004. libsodium everywhere; symmetric-only encryption of user data

- Status: accepted
- Date: 2026-12-15

## Context and problem statement
Synced data must stay confidential against a future quantum adversary (harvest now, decrypt later), and both apps must interoperate.

## Decision drivers
- Post-quantum resistance for stored data
- Proven, audited libraries
- One implementation underneath both apps

## Considered options
- Public-key encryption (ECDH) per device
- Post-quantum KEMs in the browser (not available in WebCrypto)
- Symmetric-only design with passphrase-derived keys (libsodium)

## Decision outcome
Symmetric-only: a random Account Data Key wrapped by Argon2id- and recovery-key-derived keys; records encrypted with XChaCha20-Poly1305. libsodium via swift-sodium and libsodium.js (sumo). See SECURITY.md §3 and §5.

### Consequences
No asymmetric device-to-device features (e.g. sharing with other users) without a future PQ design.
