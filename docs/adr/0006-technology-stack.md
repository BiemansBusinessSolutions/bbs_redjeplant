# 0006. Technology stack

- Status: accepted
- Date: 2026-12-15

## Context and problem statement
Each part needs a proven, maintainable stack that fits the hosting (Infomaniak Apache/PHP).

## Decision drivers
- Proven tools
- Small bundles
- Runs on shared hosting

## Considered options
- Web: Svelte 5/SvelteKit static, React, Vue
- Server: Slim 4, Laravel, plain PHP
- iOS storage: GRDB, SwiftData
- Pipeline/ML: Python, Node

## Decision outcome
Svelte 5 + SvelteKit (static adapter) for the web; Slim 4 on PHP 8.3+ for the server; GRDB for iOS storage (runs the shared SQL migrations); Python for the data pipeline and ML (coremltools is Python-only).

### Consequences
Svelte has a smaller ecosystem than React.
