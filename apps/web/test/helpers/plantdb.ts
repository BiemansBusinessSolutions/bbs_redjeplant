// Builds the real plant.db with the data pipeline once per test run and opens it with sqlite-wasm.
import { execFileSync } from 'node:child_process';
import { mkdtempSync, readFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import sqlite3InitModule from '@sqlite.org/sqlite-wasm';
import { openPlantDb, type PlantDb } from '../../src/lib/plantdb/open.ts';

const root = resolve(import.meta.dirname, '../../../..');
let cached: { bytes: Uint8Array; manifest: { size: number; sha384: string } } | undefined;

export function builtPlantDb() {
  if (!cached) {
    const out = mkdtempSync(join(tmpdir(), 'rjp-plantdb-'));
    const python = process.platform === 'win32' ? 'python' : 'python3';
    execFileSync(python, ['-m', 'data.pipeline.build', out, '--data-version', '2000.01.01'], { cwd: root, stdio: 'ignore' });
    cached = {
      bytes: new Uint8Array(readFileSync(join(out, 'plant.db'))),
      manifest: JSON.parse(readFileSync(join(out, 'manifest.json'), 'utf8'))
    };
  }
  return cached;
}

export async function openBuiltPlantDb(): Promise<PlantDb> {
  const sqlite3 = await sqlite3InitModule();
  return openPlantDb(sqlite3, builtPlantDb().bytes);
}
