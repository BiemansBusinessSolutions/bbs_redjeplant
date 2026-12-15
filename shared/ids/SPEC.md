# Identifier specification

Applies to every platform (iOS, web, server, data pipeline). Rationale: [ADR 0003](../../docs/adr/0003-identifiers.md).

## Kinds

| Kind | Format | Used for |
|------|--------|----------|
| User data, accounts, sessions, sync records | **UUIDv7** ([RFC 9562 §5.7](https://www.rfc-editor.org/rfc/rfc9562#section-5.7)) | Generated on the device; time-ordered |
| Plant-DB entities (species, images, …) | **UUIDv5** ([RFC 9562 §5.5](https://www.rfc-editor.org/rfc/rfc9562#section-5.5)) | Deterministic across rebuilds |
| Secrets (session tokens, e-mail codes, recovery keys) | 256-bit random values, **not UUIDs** | — |

## Canonical form
Lowercase, hyphenated, 36 characters, e.g. `01a27998-d2ba-76e8-a28f-e7d152df59ba`.
Stored as `TEXT` in SQLite and as `BINARY(16)` in MariaDB.

UUIDv7 validation pattern:

```
^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$
```

## UUIDv5 for plant data
- Namespace: **`897fbd33-025e-4924-985e-01cd29f47153`** (fixed forever).
- Name: the stable source key, `wikidata:<QID>` (preferred), otherwise `gbif:<taxonKey>`.
- Example: `uuidv5(namespace, "gbif:2868241")` = `3a0d30ad-8e9b-56ef-8107-c5967c422e04`.
- IDs are **never reused**. A renamed or merged species keeps its old ID in `species_alias`.

## Hybrid logical clock (HLC) string
Format: `<unix_ms>-<counter>-<device_id>`
- `unix_ms`: milliseconds since the Unix epoch, 13 digits, zero-padded.
- `counter`: 4 lowercase hex digits.
- `device_id`: the device's UUIDv7.

HLC strings compare correctly as plain strings. Example: `1797328380000-0000-01a27998-d2ba-76e8-a28f-e7d152df59ba`.

## Conformance
Vectors: [`shared/conformance/ids/`](../conformance/ids/). Every platform must reproduce them.
