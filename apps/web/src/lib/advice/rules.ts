// The shared care rules (shared/care-rules/rules/*.json), bundled at build time.
import type { Rule } from '@rjp/care-engine';

const files = import.meta.glob<{ rules: Rule[] }>('../../../../../shared/care-rules/rules/*.json', {
  import: 'default',
  eager: true
});

export const RULES: Rule[] = Object.keys(files)
  .sort()
  .flatMap((path) => files[path]?.rules ?? []);
