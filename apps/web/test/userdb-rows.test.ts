import { describe, expect, it } from 'vitest';
import vectors from '../../../shared/conformance/sync/rows.json' with { type: 'json' };
import { validateRow, type TableName } from '../src/lib/userdb/rows.ts';
import { UserRepo } from '../src/lib/userdb/repo.ts';
import { openMemoryUserDb } from './helpers/userdb.ts';

describe('the shared rows', () => {
  it('are accepted, and fit in the database', async () => {
    const repo = UserRepo.open(await openMemoryUserDb(), () => new Date(2026, 1, 1, 12, 0));
    for (const { table, row } of vectors.accepted) expect(validateRow(table as TableName, row), table).toMatchObject({ row, extra: {} });
    repo.syncApply(vectors.accepted.map(({ table, row }, i) => ({ name: `${i}`, version: 1, json: JSON.stringify({ table, row }) })), 'test', 1);
    expect(repo.listPlants().map((p) => p.nickname)).toEqual(['Fikkie']);
  });

  it.each(vectors.refused)('are refused with $name', ({ of, column, value }) => {
    const { table, row } = vectors.accepted[of]!;
    expect(validateRow(table as TableName, { ...row, [column]: value })).toBeUndefined();
  });

  it('can leave out what is optional', () => {
    const id = '01a27998-d2ba-76e8-a28f-e7d152df59ba';
    const row = { id, created_at: '2026-01-01T00:00:00.000Z', updated_at: '2026-01-01T00:00:00.000Z', hlc: `1767225600000-0000-${id}` };
    expect(validateRow('plant', row)?.row).toMatchObject({ nickname: null, species_id: null, deleted_at: null });
  });
});
