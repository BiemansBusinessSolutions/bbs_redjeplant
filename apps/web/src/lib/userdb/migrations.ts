// The shared user-DB migrations and their lock, bundled at build time.
import type { Migration } from './migrate.ts';
import lock from '../../../../../shared/user-db/migrations.lock.json';

const files = import.meta.glob<string>('../../../../../shared/user-db/migrations/*.sql', {
  query: '?raw',
  import: 'default',
  eager: true
});

export const MIGRATIONS: Migration[] = Object.entries(files)
  .map(([path, sql]) => ({ name: path.slice(path.lastIndexOf('/') + 1), sql }))
  .sort((a, b) => (a.name < b.name ? -1 : a.name > b.name ? 1 : 0));

export const LOCK: Record<string, string> = lock;
