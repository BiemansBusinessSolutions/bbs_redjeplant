# 0005. Care rules as JsonLogic data over a shared facts object

- Status: accepted
- Date: 2026-12-15

## Context and problem statement
The care engine must give identical advice on iOS and web.

## Decision drivers
- Identical behaviour
- Explainable, testable rules
- No date logic duplicated in rule files

## Considered options
- Hand-written engine per platform
- Declarative JsonLogic rules + shared facts spec + conformance vectors

## Decision outcome
Rules are JsonLogic JSON evaluated over a precomputed facts object; both engines pass `shared/conformance/care-engine`. iOS uses a small in-house evaluator (the existing Swift library is little maintained), validated against the official JsonLogic tests.

### Consequences
An in-house Swift evaluator to maintain for the operator subset.
