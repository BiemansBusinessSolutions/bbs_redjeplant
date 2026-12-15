# 0007. Minimum iOS version 26

- Status: accepted
- Date: 2026-12-15

## Context and problem statement
Foundation Models (on-device language model) and CryptoKit ML-DSA/ML-KEM require iOS 26.

## Decision drivers
- On-device AI
- Post-quantum signature verification
- Current SwiftUI

## Considered options
- iOS 17+
- iOS 26+

## Decision outcome
iOS 26 is the minimum.

### Consequences
Excludes devices that cannot run iOS 26.
