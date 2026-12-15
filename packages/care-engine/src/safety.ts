import type { Rule } from './types.ts';

/** The JsonLogic operators care rules may use. Every platform's evaluator supports exactly these. */
export const ALLOWED_OPERATORS: readonly string[] =
  ['var', '===', '!==', '<', '<=', '>', '>=', 'and', 'or', '!', 'in', '*'];

/** Facts that can be null; they must be guarded before comparisons. */
export const NULLABLE_FACTS: readonly string[] =
  ['days_since_watered', 'days_since_fertilised', 'days_since_repotted'];

/** Operators that give wrong answers on null input in JavaScript (null >= 0 is true; null * 30 is 0). */
const NULL_UNSAFE = new Set(['<', '<=', '>', '>=', '*']);

const isOperation = (node: unknown): node is Record<string, unknown> =>
  typeof node === 'object' && node !== null && !Array.isArray(node) && Object.keys(node).length === 1;

/** The nullable fact X if `node` is a guard of the form {"!==": [{"var": X}, null]}. */
function guardedFact(node: unknown): string | null {
  if (!isOperation(node)) return null;
  const args = node['!=='];
  if (!Array.isArray(args) || args.length !== 2 || args[1] !== null) return null;
  const operand = args[0];
  if (!isOperation(operand) || typeof operand['var'] !== 'string') return null;
  return NULLABLE_FACTS.includes(operand['var']) ? operand['var'] : null;
}

const varName = (node: unknown): string | null =>
  isOperation(node) && typeof node['var'] === 'string' ? node['var'] : null;

/**
 * Checks a rule for unknown operators and for nullable facts used in comparisons or arithmetic
 * without a preceding guard in the same `and`. Returns a list of problems; empty means safe.
 */
export function validateRuleSafety(rule: Rule): string[] {
  const problems: string[] = [];

  const walk = (node: unknown, guarded: ReadonlySet<string>): void => {
    if (Array.isArray(node)) {
      for (const item of node) walk(item, guarded);
      return;
    }
    if (typeof node !== 'object' || node === null) return;
    const keys = Object.keys(node);
    if (keys.length !== 1) {
      problems.push(`${rule.id}: object with ${keys.length} keys is not a JsonLogic operation`);
      return;
    }
    const op = keys[0] as string;
    const args = (node as Record<string, unknown>)[op];
    if (!ALLOWED_OPERATORS.includes(op)) {
      problems.push(`${rule.id}: operator "${op}" is not allowed`);
      return;
    }
    if (op === 'var') return;
    const list = Array.isArray(args) ? args : [args];

    if (NULL_UNSAFE.has(op)) {
      for (const arg of list) {
        const name = varName(arg);
        if (name !== null && NULLABLE_FACTS.includes(name) && !guarded.has(name)) {
          problems.push(`${rule.id}: "${name}" is used with "${op}" without a preceding null guard`);
        }
      }
    }

    if (op === 'and') {
      const local = new Set(guarded);
      for (const arg of list) {
        walk(arg, local);
        const fact = guardedFact(arg);
        if (fact !== null) local.add(fact);
      }
      return;
    }
    for (const arg of list) walk(arg, guarded);
  };

  walk(rule.when, new Set());
  return problems;
}
