import { beforeEach, describe, expect, it } from 'vitest';
import { handleRequest, WRITE_METHODS, type Request } from '../src/lib/userdb/protocol.ts';
import { UserRepo } from '../src/lib/userdb/repo.ts';
import { openMemoryUserDb } from './helpers/userdb.ts';

let repo: UserRepo;
beforeEach(async () => {
  repo = UserRepo.open(await openMemoryUserDb());
});

describe('handleRequest', () => {
  it('dispatches a repository method and echoes the request id', () => {
    const res = handleRequest(repo, { id: 1, method: 'addPlant', args: [{ speciesId: null }] });
    expect(res).toMatchObject({ id: 1, ok: true });
    expect(res.ok && res.value).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
    const list = handleRequest(repo, { id: 2, method: 'listPlants', args: [] });
    expect(list.ok && (list.value as unknown[]).length).toBe(1);
  });

  it('allows restoring a deleted care event and counts it as a write', () => {
    const plant = repo.addPlant({ speciesId: null });
    const ev = repo.logCare(plant, 'watered', '2026-01-30T00:30:00+01:00');
    repo.deleteCareEvent(ev);
    expect(handleRequest(repo, { id: 6, method: 'restoreCareEvent', args: [ev] })).toMatchObject({ id: 6, ok: true });
    expect(repo.listCareEvents(plant)).toHaveLength(1);
    expect(WRITE_METHODS.has('restoreCareEvent')).toBe(true);
  });

  it('rejects a method that is not part of the protocol', () => {
    const res = handleRequest(repo, { id: 3, method: 'dropTables', args: [] } as unknown as Request);
    expect(res).toMatchObject({ id: 3, ok: false });
  });

  it('rejects an inherited property name', () => {
    expect(handleRequest(repo, { id: 4, method: 'constructor', args: [] } as unknown as Request)).toMatchObject({ ok: false });
  });

  it('returns a repository error as a message', () => {
    const res = handleRequest(repo, { id: 5, method: 'logCare', args: ['01a27998-d2ba-76e8-a28f-000000000000', 'watered', '2026-01-30T00:30:00+01:00'] });
    expect(res).toMatchObject({ id: 5, ok: false });
    expect(!res.ok && res.error).toMatch(/No plant/);
  });
});
