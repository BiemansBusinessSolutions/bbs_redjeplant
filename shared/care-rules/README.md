# Care rules

The care engine turns a plant's **care profile**, its **care log** and its **symptoms** into ranked
advice. iOS and web implement it separately; both must produce exactly the results in
[`shared/conformance/care-engine/`](../conformance/care-engine/). Rationale: [ADR 0005](../../docs/adr/0005-care-rules-jsonlogic.md).
The TypeScript reference implementation is [`packages/care-engine`](../../packages/care-engine).

## 1. Facts
Before any rule runs, each app computes a **facts object** ([`facts.schema.json`](facts.schema.json))
using these rules:

1. An event's **local date** is the first 10 characters of `occurred_at`: the date as written, in its
   own offset. It is **never** converted to UTC.
2. `days_since_<type>` = calendar days from the **latest** local date of that event type that is
   **≤ `today`**, to `today`. Events dated after `today` are ignored. `null` if there is none.
3. `season` comes from the month of `today` (meteorological, northern hemisphere): Dec–Feb `winter`,
   Mar–May `spring`, Jun–Aug `summer`, Sep–Nov `autumn`.
4. `symptoms` = the input symptoms, de-duplicated and sorted ascending.
5. `water_need`, `soil_moisture_pref`, `light_pref` and `repot_interval_months` are copied from the care profile.

## 2. Rules
Rule files live in [`rules/`](rules/) and follow [`rule.schema.json`](rule.schema.json). Each rule has an
`id`, a `weight` (1–100), a `cause` and `actions` (i18n keys from [`shared/i18n`](../i18n/)), and a
JsonLogic condition `when`.

### Evaluation
- A rule **matches** when `truthy(apply(when, facts))`, using JsonLogic truthiness.
- The result is the matching rules, sorted by `weight` **descending**, then `id` **ascending**.

### Allowed operators
Only `var`, `===`, `!==`, `<`, `<=`, `>`, `>=`, `and`, `or`, `!`, `in`, `*`. Every platform's evaluator
supports exactly this subset. Loose equality (`==`) is not allowed.

### Null guards
`days_since_watered`, `days_since_fertilised` and `days_since_repotted` can be `null`. In JavaScript
`null >= 0` is `true` and `null * 30` is `0`, so a nullable fact may only be used with `<`, `<=`, `>`,
`>=` or `*` **after** a guard `{"!==": [{"var": X}, null]}` earlier in the same `and`. The reference
engine's `validateRuleSafety` enforces this in CI.
