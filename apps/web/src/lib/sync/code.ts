// The plant code: twelve plant names that open a garden (shared/sync/SPEC.md §1).
import { sha256 } from '@noble/hashes/sha2.js';
import list from '../../../../../shared/sync/plants.txt?raw';

export const PLANTS: readonly string[] = list.trimEnd().split('\n');
export const CODE_LENGTH = 12;
const RANDOM_BYTES = 14;
const LINK = 'https://redjeplant.nl/sync#';

/** Why a text is not a code: too few or many names, a name that is not in the list, or a name or the order is wrong. */
export type CodeProblem = { why: 'count'; count: number } | { why: 'unknown'; word: string } | { why: 'check' };
export type ReadCode = { ok: true; entropy: Uint8Array } | ({ ok: false } & CodeProblem);

export const newEntropy = (): Uint8Array => crypto.getRandomValues(new Uint8Array(RANDOM_BYTES));

/** The twelve names of a code. */
export function codeNames(entropy: Uint8Array): string[] {
  if (entropy.length !== RANDOM_BYTES) throw new Error('A code has 14 bytes');
  let bits = 0n;
  for (const byte of [...entropy, sha256(entropy)[0]!]) bits = (bits << 8n) | BigInt(byte);
  return Array.from({ length: CODE_LENGTH }, (_, i) => PLANTS[Number((bits >> BigInt(10 * (CODE_LENGTH - 1 - i))) & 1023n)]!);
}

export const codeLink = (entropy: Uint8Array): string => LINK + codeNames(entropy).join('-').toLowerCase();

const plain = (text: string): string => text.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();

/** The names in the list that start with what somebody typed so far. */
export function suggestPlants(typed: string): string[] {
  const start = plain(typed.trim());
  return start ? PLANTS.filter((name) => name.toLowerCase().startsWith(start)) : [];
}

/** The plant that a word means: four letters are enough, and more letters have to fit. */
export function findPlant(word: string): string | undefined {
  const w = plain(word);
  return w.length < 4 ? undefined : PLANTS.find((name) => name.toLowerCase().startsWith(w));
}

/** The words in what somebody typed or pasted: a list with numbers, one name per line, or the link. */
export function codeWords(text: string): string[] {
  const names = text.includes('#') ? text.slice(text.indexOf('#') + 1) : text;
  return names.normalize('NFD').replace(/\p{M}/gu, '').split(/[^\p{L}]+/u).filter(Boolean);
}

export function readCode(text: string): ReadCode {
  const words = codeWords(text);
  const numbers: number[] = [];
  for (const word of words) {
    const name = findPlant(word);
    if (!name) return { ok: false, why: 'unknown', word };
    numbers.push(PLANTS.indexOf(name));
  }
  if (numbers.length !== CODE_LENGTH) return { ok: false, why: 'count', count: numbers.length };
  let bits = numbers.reduce((all, n) => (all << 10n) | BigInt(n), 0n);
  const bytes = new Uint8Array(RANDOM_BYTES + 1);
  for (let i = RANDOM_BYTES; i >= 0; i--) {
    bytes[i] = Number(bits & 255n);
    bits >>= 8n;
  }
  const entropy = bytes.slice(0, RANDOM_BYTES);
  return sha256(entropy)[0] === bytes[RANDOM_BYTES] ? { ok: true, entropy } : { ok: false, why: 'check' };
}
