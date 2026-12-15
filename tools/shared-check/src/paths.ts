import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

/** Absolute path of the repository root. */
export const repoRoot: string = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');

/** Absolute path inside the `shared/` directory. */
export function sharedPath(...segments: string[]): string {
  return join(repoRoot, 'shared', ...segments);
}
