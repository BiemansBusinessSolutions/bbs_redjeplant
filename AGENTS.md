# AGENTS.md

Instructions for AI coding agents and contributors working on **Red je plant** (redjeplant.nl).

**Read [docs/PROJECT_CHARTER.md](docs/PROJECT_CHARTER.md) first.** It defines the purpose,
the non-negotiable principles and the architecture of this project.

## Hard rules (summary of the charter)
1. All code, identifiers, comments, commits and developer docs are in **English**. User-facing text goes into i18n files, in Dutch first.
2. **No account is required** for any core feature. User data is **local-first**.
3. **AI runs on the user's device**, species identification included. Never send the user's photos, plants, care log, notes or context to an AI service (charter §7.1, §7.3).
4. The plant logic is free. Only **sync** (an account) is paid. Never put free features behind the paywall.
5. Only use plant data whose licence allows redistribution, and record its provenance.
6. The licence is **PolyForm Noncommercial 1.0.0** (source-available, not OSI open source).
7. **Never merge an outside contribution** until the owner has confirmed a CLA with that contributor.
8. **App texts state what the user needs, and no more.** No overstatement, and no reassurances about things that are normal (charter P7).
9. **Never commit company registration details** (Chamber of Commerce number, VAT ID, address) anywhere in this repo. They appear only in the web app footer and on the About screens of the web and mobile app, and the address only in the web app's About section, injected from untracked config at deploy/build time (charter §3.5).

If a change conflicts with the charter, update the charter first, in its own commit, and explain why.
