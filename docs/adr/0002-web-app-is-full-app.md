# 0002. The web app is a full, mobile-first app

- Status: accepted
- Date: 2026-12-15

## Context and problem statement
Choice between a full web app and a landing page that nudges users to the iPhone app.

## Decision drivers
- Android users (about half of NL phones) need an app
- Sync across devices and browsers must be worth paying for
- Launch before App Store review

## Considered options
- A full mobile-first web app (PWA)
- A landing and account page only

## Decision outcome
A full mobile-first PWA. On desktop it shows an introduction, a nudge to the phone (QR code), account management and the full app.

### Consequences
A second client to build and maintain (see ADR 0001).
