# 0001. Two native clients sharing specifications and data

- Status: accepted
- Date: 2026-12-15

## Context and problem statement
The iPhone app is the main product and must feel fully native, while a full web app serves Android and desktop users. Logic must behave identically on both.

## Decision drivers
- App Store appeal and native feel
- Identical behaviour on both platforms
- Small team

## Considered options
- A. Two native apps (SwiftUI + web) sharing specs and data
- B. One web codebase in a native shell (Capacitor) with Swift plugins
- C. Native iOS app; web is only a landing/account page

## Decision outcome
Option A. Everything that can be expressed as language-neutral data or a specification lives once in `shared/`; logic written twice must pass the same conformance vectors in CI.

### Consequences
Two implementations of the care engine, crypto and sync; mitigated by conformance vectors and by using libsodium on both platforms.
