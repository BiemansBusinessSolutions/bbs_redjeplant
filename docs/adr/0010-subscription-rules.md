# 0010. One subscription for all platforms

- Status: accepted
- Date: 2026-12-15

## Context and problem statement
Users may buy via Apple (in the iOS app) or Stripe (on the web; Mollie until 2026-12-16).

## Decision drivers
- Fairness to users
- App Store rules (§3.1.1, §3.1.3(b))
- Hosting costs

## Considered options
- Separate entitlements per platform
- One entitlement for all platforms

## Decision outcome
One subscription works on all platforms; the iOS app always offers In-App Purchase. When it ends, device data is untouched; server ciphertext is kept 90 days with reminders, then deleted. Photos are downscaled before sync; fair-use limit about 2 GB per account.

### Consequences
Apple's commission on iOS purchases.
