import { bytesToHex, hexToBytes } from '@noble/hashes/utils.js';
import { expect, type Page } from '@playwright/test';
import { sha256 } from '@noble/hashes/sha2.js';
import { deriveRoot, GardenKeys } from '../src/lib/sync/crypto.ts';
import type { TableName } from '../src/lib/userdb/rows.ts';
import { FakeServer } from '../test/helpers/sync-server.ts';

// Puts plants in the browser as another device would: through sync, with a server of its own. The site needs no plant DB for it.

type Row = Record<string, unknown> & { id: string };

const entropy = new Uint8Array(14);
let keys: Promise<GardenKeys> | undefined;

/** The code of `entropy` as a link writes it, by number: node cannot read plants.txt as the site does. */
async function hash(): Promise<string> {
  const { readFileSync } = await import('node:fs');
  const plants = readFileSync(new URL('../../../shared/sync/plants.txt', import.meta.url), 'utf8').trimEnd().split('\n');
  const bits = [...entropy, sha256(entropy)[0]!].map((b) => b.toString(2).padStart(8, '0')).join('');
  return bits.match(/.{10}/g)!.map((b) => plants[parseInt(b, 2)]!.toLowerCase()).join('-');
}

/** Returns what the server has of a table later, decrypted. With `stay` false the device stops syncing afterwards. */
export async function seed(page: Page, tables: Partial<Record<TableName, Row[]>>, { stay = true, photos = {} as Record<string, Uint8Array> } = {}): Promise<(table: TableName) => Row[]> {
  const garden = await (keys ??= deriveRoot(entropy).then((root) => new GardenKeys(root)));
  const server = new FakeServer();
  await server.fetch('/v1/sync/garden', { method: 'PUT', headers: { Authorization: `Bearer ${garden.token}` } });
  const g = server.of(garden.token);
  g.state = 'active';
  for (const [table, rows] of Object.entries(tables)) {
    for (const row of rows) {
      const name = garden.recordName(row.id);
      g.records.set(bytesToHex(name), { seq: ++g.seq, version: 1, data: Buffer.from(garden.sealRecord(name, 1, JSON.stringify({ table, row }))).toString('base64') });
    }
  }
  for (const [id, jpeg] of Object.entries(photos)) {
    const name = garden.photoName(id);
    g.photos.set(bytesToHex(name), garden.sealPhoto(name, jpeg));
  }
  const url = '**/v1/sync/**';
  await page.route(url, async (route) => {
    const request = route.request();
    const body = request.postDataBuffer();
    const answer = await server.fetch(request.url(), {
      method: request.method(),
      headers: { Authorization: (await request.headerValue('authorization')) ?? '' },
      ...(body ? { body: request.url().includes('/photos/') ? new Uint8Array(body) : body.toString() } : {})
    });
    await route.fulfill({ status: answer.status, headers: { 'Content-Type': answer.headers.get('content-type') ?? '' }, body: Buffer.from(await answer.arrayBuffer()) });
  });
  await page.goto(`/sync#${await hash()}`);
  await page.getByRole('button', { name: /^(Koppel dit apparaat|Connect this device)$/ }).click();
  await expect(page.getByText(/^(Bijgewerkt|Updated):/)).toBeVisible({ timeout: 20_000 });
  if (!stay) {
    await page.getByRole('button', { name: 'Stop op dit apparaat' }).click();
    await page.locator('.confirm').getByRole('button', { name: 'Stop op dit apparaat' }).click();
    await expect(page.getByRole('button', { name: 'Maak een plantencode' })).toBeVisible();
    await page.unroute(url);
  }
  return (table) =>
    [...g.records].flatMap(([name, r]) => {
      const record = JSON.parse(garden.openRecord(hexToBytes(name), r.version, Buffer.from(r.data, 'base64'))) as { table: string; row: Row };
      return record.table === table ? [record.row] : [];
    });
}
