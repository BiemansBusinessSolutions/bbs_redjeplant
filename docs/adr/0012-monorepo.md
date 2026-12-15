# 0012. One repository (monorepo)

- Status: accepted
- Date: 2026-12-15

## Context and problem statement
Shared contracts, two apps, a server, a data pipeline and ML code must evolve together.

## Decision drivers
- Atomic changes across contracts and both apps
- One CI, one licence, one CLA
- Agent discoverability (AGENTS.md)

## Considered options
- One monorepo
- Separate repos per app/server/data

## Decision outcome
One monorepo. Split only for different visibility (e.g. a private ops repo for deployment notes and encrypted signing certificates), a different licence or owner, or a part with its own external consumers and release cadence (e.g. an open plant dataset). Large binaries (models, datasets, built DBs) never go into Git; they live in GitHub Releases or on the host. Slow CI is solved with path filters, not splits.

### Consequences
A larger repository; mitigated by path-filtered CI.
