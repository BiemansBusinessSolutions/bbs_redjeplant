# Contributing to Red je plant

Thank you for your interest! Outside contributions are **welcome but limited**: they are reviewed case by case.

## Before you start
1. **Open an issue first** to discuss your idea. Please don't send unannounced pull requests.
2. Read [AGENTS.md](AGENTS.md) and the [project charter](docs/PROJECT_CHARTER.md). They define what this project is and its hard rules.

## Contributor License Agreement (CLA)
Red je plant is source-available under the [PolyForm Noncommercial License 1.0.0](LICENSE). The project
also runs a paid sync service, so **before any outside contribution can be merged, you agree to a
Contributor License Agreement with the maintainer**. The maintainer contacts you about this in your
pull request. Nothing is merged without a confirmed CLA.

## How we work
- **English only** for code, comments, commit messages, issues and pull requests. User-facing text lives in `shared/i18n` (Dutch first).
- Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/).
- Every change comes with tests; CI must be green.
- Shared contracts (`shared/`) are the single source of truth for both apps; see [ARCHITECTURE.md](docs/architecture/ARCHITECTURE.md) §5.
- Plant data: only open, factual sources. Never copy text or data from copyrighted sites (charter §8.3).
- Never commit secrets or company registration details (AGENTS.md rule 8).
