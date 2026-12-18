# Red je plant 🌿

**Free, private plant care.** Identify your plant from a photo, get clear care advice, and keep a
simple care log. No account, no subscription.

> *Red je plant* is Dutch for "save your plant".

**Status:** early planning, with no working app yet. The plan is in the
[project charter](docs/PROJECT_CHARTER.md).

## What it will do

- 📷 **Identify a plant from a photo.** If the app isn't sure, it shows a short list of likely plants and you pick the right one.
- 💧 **Care advice:** watering, light, soil, repotting, toxicity, and how to fix problems such as drooping or yellow leaves.
- 📝 **A quick care log:** "watered", "repotted" and similar in one tap. Reminders and advice use this log.
- 🔎 **A large plant encyclopedia** that works offline, with search that understands plain Dutch descriptions.

## Principles

- **Free logic.** Identification, advice, the plant database and local storage are free, for good.
- **No account needed.** Your data stays on your device.
- **Personal AI runs on your device.** Your plants, notes and care log are never sent to an AI
  service. Online species recognition ([Pl@ntNet](https://plantnet.org/)) is optional and sends only
  the photo, with location and other metadata removed.
- **Pay only for sync.** If you want your plants on several devices or browsers, an optional paid
  account syncs them, end-to-end encrypted. The fee covers the infrastructure, security and hosting; the knowledge stays free.

## Platforms

- **Web app** at [redjeplant.nl](https://redjeplant.nl), installable as a PWA (planned)
- **iOS app** with native features (planned)

## Deploying

Every push to `main` that passes the checks goes live on redjeplant.nl on its own. GitHub builds an attested release,
and the site pulls and verifies it. GitHub holds no login for the server. A new plant-db release (data-release
workflow) goes live with the next push to `main`; re-running deploy for a commit that is already live changes nothing. How it works:
[ARCHITECTURE.md §11](docs/architecture/ARCHITECTURE.md#11-deployment). The one-time setup is
`bash scripts/setup-deploy.sh <user>@<host>`, and an emergency rollback is `bash scripts/rollback.sh <user>@<host>`.

## Contributing

Contributions are welcome but limited and reviewed case by case. Before any outside contribution
can be merged, you'll need to agree to a Contributor License Agreement (CLA). The maintainer will
contact you about this in your pull request. Please open an issue to discuss an idea before you start work on it.

Code, comments and commit messages are written in **English**. Agents and contributors: start with
[AGENTS.md](AGENTS.md) and the [project charter](docs/PROJECT_CHARTER.md).

## Licence

Source-available under the [PolyForm Noncommercial License 1.0.0](LICENSE). You may use, study,
modify and share this code for **personal and other noncommercial purposes**. Commercial use is not
allowed. This is not an OSI-approved open-source licence.

"Red je plant", its logo and the domain are not covered by the licence; forks must use a different name.

© 2026 Biemans Business Solutions
