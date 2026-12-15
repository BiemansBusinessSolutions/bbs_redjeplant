# 0003. UUIDv7 for user data, UUIDv5 for plant data, random values for secrets

- Status: accepted
- Date: 2026-12-15

## Context and problem statement
The founder prefers GUIDs over sequential IDs; devices create records offline.

## Decision drivers
- Offline creation without collisions
- Efficient database indexes
- Stable species IDs across database rebuilds

## Considered options
- UUIDv4 everywhere
- UUIDv7 for user data + UUIDv5 for plant-DB entities
- Auto-increment integers

## Decision outcome
UUIDv7 (RFC 9562 §5.7) for user data, accounts, sessions and sync records; UUIDv5 from the project namespace and a stable source key for plant-DB entities; 256-bit random values (not UUIDs) for secrets. Details: `shared/ids/SPEC.md`.

### Consequences
UUIDv7 reveals creation time; accepted because the server sees IDs only next to ciphertext.
