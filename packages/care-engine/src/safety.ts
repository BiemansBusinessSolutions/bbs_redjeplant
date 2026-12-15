import type { Rule } from './types.ts';

/** The JsonLogic operators care rules may use. Every platform's evaluator supports exactly these. */
export const ALLOWED_OPERATORS: readonly string[] =
  ['var', '===', '!==', '<', '<=', '>', '>=', 'and', 'or', '!', 'in', '*'];

/** Facts that can be null; they must be guarded before comparisons. */
export const NULLABLE_FACTS: readonly string[] =
  ['days_since_watered', 'days_since_fertilised', 'days_since_repotted'];

/** Facts that hold arrays; the only facts allowed as the second operand of `in`. */
export const ARRAY_FACTS: readonly string[] = ['symptoms'];

/** Operators that give wrong answers on null input in JavaScript (null >= 0 is true; null * 30 is 0). */
const NULL_UNSAFE = new Set(['<', '<=', '>', '>=', '*']);

/** Exact argument count per operator; `*` needs at least 2, `and`/`or` at least 1. */
const EXACT_ARITY: Readonly<Record<string, number>> =
  { '===': 2, '!==': 2, '<': 2, '<=': 2, '>': 2, '>=': 2, in: 2, '!': 1 };
const MIN_ARITY: Readonly<Record<string, number>> = { '*': 2, and: 1, or: 1 };

const isLiteral = (node: unknown): boolean =>
  node === null || ['string', 'number', 'boolean'].includes(typeof node);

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
    if (op === 'var') {
      if (typeof args !== 'string') problems.push(`${rule.id}: "var" must name a fact as a plain string`);
      return;
    }
    if (!Array.isArray(args)) {
      problems.push(`${rule.id}: arguments of "${op}" must be an array`);
      return;
    }
    const list: unknown[] = args;

    const exact = EXACT_ARITY[op];
    const min = MIN_ARITY[op];
    if ((exact !== undefined && list.length !== exact) || (min !== undefined && list.length < min)) {
      problems.push(`${rule.id}: "${op}" has ${list.length} arguments`);
    }

    if (op === 'in') {
      const haystack = list[1];
      const name = varName(haystack);
      if (!Array.isArray(haystack) && !(name !== null && ARRAY_FACTS.includes(name))) {
        problems.push(`${rule.id}: second operand of "in" must be an array literal or an array fact`);
      }
    }

    if (NULL_UNSAFE.has(op)) {
      for (const arg of list) {
        const allowed = isLiteral(arg) || varName(arg) !== null || (isOperation(arg) && '*' in arg);
        if (!allowed) problems.push(`${rule.id}: operands of "${op}" must be a var, a literal or "*"`);
      }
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
