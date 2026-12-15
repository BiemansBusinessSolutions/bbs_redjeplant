import { describe, expect, it } from 'vitest';
import { findLockViolations } from '../src/lock.ts';

const base = { '0001_init.sql': 'aaa', '0002_add.sql': 'bbb' };

describe('findLockViolations', () => {
  it('unchanged lock is fine', () => {
    expect(findLockViolations(base, { ...base })).toEqual([]);
  });

  it('appending a migration is fine', () => {
    expect(findLockViolations(base, { ...base, '0003_more.sql': 'ccc' })).toEqual([]);
  });

  it('changed hash of an existing migration is a violation', () => {
    expect(findLockViolations(base, { ...base, '0001_init.sql': 'zzz' })).toEqual([
      '0001_init.sql: hash changed (shipped migrations must never be edited)',
    ]);
  });

  it('removed migration is a violation', () => {
    expect(findLockViolations(base, { '0002_add.sql': 'bbb' })).toEqual([
      '0001_init.sql: removed (shipped migrations must never be deleted)',
    ]);
  });

  it('empty base allows anything', () => {
    expect(findLockViolations({}, base)).toEqual([]);
  });
});
