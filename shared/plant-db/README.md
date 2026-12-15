# Plant DB schema

A read-only SQLite database, built by the data pipeline (`data/`) and shipped to both apps as one
versioned, signed file. Design: [ARCHITECTURE.md §7.1](../../docs/architecture/ARCHITECTURE.md).

- **IDs:** UUIDv5 from the project namespace and a stable source key ([`shared/ids/SPEC.md`](../ids/SPEC.md)).
- **`db_meta`** holds at least `schema_version`, `data_version` and `built_at`.
- **Search:** `fts_species` uses the FTS5 `trigram` tokenizer (substring and case-insensitive matching;
  queries need ≥ 3 characters). The tokenizer does **not** fold diacritics, because `remove_diacritics`
  needs SQLite 3.45+, which the iOS system SQLite may not have. The pipeline therefore also inserts
  accent-stripped variants of names.
- **Embeddings:** `species_embedding.vector` holds float32 or int8 vectors; `model` names the
  embedding model and version, so several can coexist during a migration.
- **Provenance:** every imported fact has a `provenance` row (source, licence, retrieval date).
