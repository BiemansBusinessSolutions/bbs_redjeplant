/** A migrations lock: file name → SHA-256 of the file's bytes. */
export type MigrationLock = Readonly<Record<string, string>>;

/**
 * Compares the lock on the base branch with the proposed lock. Existing entries must stay exactly
 * the same (append-only); new entries are allowed. Returns a list of violations; empty means fine.
 */
export function findLockViolations(base: MigrationLock, current: MigrationLock): string[] {
  const violations: string[] = [];
  for (const [file, hash] of Object.entries(base).sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0))) {
    if (!(file in current)) {
      violations.push(`${file}: removed (shipped migrations must never be deleted)`);
    } else if (current[file] !== hash) {
      violations.push(`${file}: hash changed (shipped migrations must never be edited)`);
    }
  }
  return violations;
}
