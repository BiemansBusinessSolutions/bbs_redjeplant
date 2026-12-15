// Usage: node tools/shared-check/src/check-lock.ts <base-lock.json> <current-lock.json>
// Exits 1 when the current lock edits or removes a migration that exists on the base branch.
import { existsSync, readFileSync } from 'node:fs';
import { findLockViolations, type MigrationLock } from './lock.ts';

const [basePath, currentPath] = process.argv.slice(2);
if (!basePath || !currentPath) {
  console.error('usage: check-lock.ts <base-lock.json> <current-lock.json>');
  process.exit(2);
}
const read = (path: string): MigrationLock =>
  existsSync(path) ? (JSON.parse(readFileSync(path, 'utf8')) as MigrationLock) : {};

const violations = findLockViolations(read(basePath), read(currentPath));
for (const v of violations) console.error(`migration lock: ${v}`);
process.exit(violations.length === 0 ? 0 : 1);
