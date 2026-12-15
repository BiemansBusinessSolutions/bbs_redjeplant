import jsonLogic from 'json-logic-js';
import type { Advice, Facts, Rule } from './types.ts';

/**
 * Evaluates care rules against facts. A rule matches when its JsonLogic condition is truthy;
 * results are sorted by weight (descending), then rule id (ascending).
 */
export function evaluateRules(facts: Facts, rules: readonly Rule[]): Advice[] {
  return rules
    .filter((rule) => jsonLogic.truthy(jsonLogic.apply(rule.when as jsonLogic.RulesLogic, facts)))
    .map((rule) => ({ rule_id: rule.id, cause: rule.cause, actions: [...rule.actions], weight: rule.weight }))
    .sort((a, b) => b.weight - a.weight || (a.rule_id < b.rule_id ? -1 : a.rule_id > b.rule_id ? 1 : 0));
}
