// Messages between the page (client.ts) and the user-DB worker (worker.ts).
import type { UserRepo } from './repo.ts';

export const REPO_METHODS = [
  'addPlant',
  'updatePlant',
  'setLook',
  'setRhythm',
  'keepRhythm',
  'deletePlant',
  'setPhoto',
  'setCutout',
  'removePhoto',
  'getPhoto',
  'saveCheck',
  'setOutcome',
  'deleteCheck',
  'restoreCheck',
  'listChecks',
  'listPlants',
  'getPlant',
  'logCare',
  'listCareEvents',
  'deleteCareEvent',
  'restoreCareEvent',
  'setReminder',
  'deleteReminder',
  'listReminders',
  'exportData',
  'importData',
  'syncSettings',
  'setSyncSettings',
  'syncStartOver',
  'syncPending',
  'syncPushed',
  'syncApply',
  'syncSettle',
  'syncMissingPictures',
  'syncStorePicture'
] as const;

export type RepoMethod = (typeof REPO_METHODS)[number];

/** Methods that change data; the page re-queries after them. */
export const WRITE_METHODS: ReadonlySet<RepoMethod> = new Set(['addPlant', 'updatePlant', 'setLook', 'setRhythm', 'keepRhythm', 'deletePlant', 'setPhoto', 'setCutout', 'removePhoto', 'saveCheck', 'setOutcome', 'deleteCheck', 'restoreCheck', 'logCare', 'deleteCareEvent', 'restoreCareEvent',
  'setReminder', 'deleteReminder', 'importData']);

/** Methods that say with `true` that they brought something new from another device. */
export const MERGE_METHODS: ReadonlySet<RepoMethod> = new Set(['syncApply', 'syncSettle', 'syncStorePicture']);

/** Asks the worker to close the database; it says the same when that is done. */
export const CLOSE = 'close';

export type Request = { id: number; method: RepoMethod; args: unknown[] };
export type Response = { id: number; ok: true; value: unknown } | { id: number; ok: false; error: string };
export type ReadyMessage = { ready: true } | { ready: false; error: string };

const allowed: ReadonlySet<string> = new Set(REPO_METHODS);

export function handleRequest(repo: UserRepo, req: Request): Response {
  if (!allowed.has(req.method)) return { id: req.id, ok: false, error: `Unknown method ${String(req.method)}` };
  try {
    const fn = repo[req.method] as (...args: unknown[]) => unknown;
    return { id: req.id, ok: true, value: fn.apply(repo, req.args) };
  } catch (e) {
    return { id: req.id, ok: false, error: e instanceof Error ? e.message : String(e) };
  }
}
