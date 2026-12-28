import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { expect, test, type Page } from '@playwright/test';
import { seed } from './seed.ts';

// A photo of a plant of your own: chosen, shown on the shelf, and brought to another device. Works without the plant DB.

const id = '01a27998-0000-7000-8000-000000000001';

/** A picture as a camera makes them: larger than what is stored. */
async function photo(page: Page): Promise<Buffer> {
  const url = await page.evaluate(() => {
    const canvas = Object.assign(document.createElement('canvas'), { width: 1500, height: 2000 });
    const context = canvas.getContext('2d')!;
    context.fillStyle = '#2a7';
    context.fillRect(200, 200, 1100, 1600);
    return canvas.toDataURL('image/png');
  });
  return Buffer.from(url.split(',')[1]!, 'base64');
}

test('a photo of your own plant is on the shelf and on another device', async ({ page }) => {
  const record = { created_at: '2026-01-01T09:00:00.000Z', updated_at: '2026-01-01T09:00:00.000Z' };
  const synced = await seed(page, {
    plant: [{ id, nickname: 'Fikkie', ...record, hlc: `1767258000000-0001-${id}` }]
  });

  await page.goto(`/plants/${id}/look?tab=photo`);
  await page.locator('.photo input').last().setInputFiles({ name: 'notes.txt', mimeType: 'text/plain', buffer: Buffer.from('no picture') });
  await expect(page.getByRole('alert')).toBeVisible();
  await page.locator('.photo input').last().setInputFiles({ name: 'plant.png', mimeType: 'image/png', buffer: await photo(page) });
  const framed = page.locator('.plantstage .plant-photo img');
  await expect(framed).toBeVisible();
  await expect.poll(() => framed.evaluate((img: HTMLImageElement) => [img.naturalWidth, img.naturalHeight])).toEqual([768, 1024]);

  await page.locator('input[name=shown]').last().press('Space');
  await expect(framed).toHaveCount(0);
  await page.locator('input[name=shown]').nth(1).press('Space');
  await expect(framed).toBeVisible();

  // Deleting it can be undone.
  await page.locator('#panel .clear').click();
  await expect(framed).toHaveCount(0);
  await page.locator('#panel .clear').click();
  await expect(framed).toBeVisible();

  await page.goto('/');
  await expect(page.locator('.plants .plant-photo img')).toBeVisible();

  // The photo and its picture go to the server, for the other devices.
  await expect.poll(() => synced('photo').filter((row) => row.deleted_at === null).length, { timeout: 15_000 }).toBe(1);
  expect(synced('plant')[0]).toMatchObject({ shown_as: 'framed' });
});

const shared = (path: string) => fileURLToPath(new URL(`../../../shared/conformance/${path}`, import.meta.url));

test('a plant is cut out of its photo like the reference, and a tap changes it', async ({ page }) => {
  test.setTimeout(120_000);
  const record = { created_at: '2026-01-01T09:00:00.000Z', updated_at: '2026-01-01T09:00:00.000Z' };
  const synced = await seed(page, {
    plant: [{ id, nickname: 'Greet', ...record, hlc: `1767258000000-0001-${id}` }]
  });
  await page.goto(`/plants/${id}/look?tab=photo`);
  await page.locator('.photo input').last().setInputFiles(shared('identification/spathiphyllum.jpg'));
  await expect(page.locator('.plantstage .plant-photo img')).toBeVisible();

  const model = page.waitForRequest((request) => request.url().includes('encoder'));
  await page.locator('input[name=shown]').first().press('Space');
  await model;
  await expect(page.locator('.plantstage .plant-photo canvas')).toBeVisible({ timeout: 90_000 });

  // It is in the garden a few seconds after a change.
  const cutout = async (than?: Buffer) => {
    let bits = Buffer.alloc(0);
    await expect.poll(() => {
      bits = Buffer.from(String(synced('photo').find((row) => row.deleted_at === null)?.cutout ?? ''), 'base64');
      return bits.length > 0 && !(than && bits.equals(than));
    }, { timeout: 20_000 }).toBe(true);
    return bits;
  };
  const pixels = (bits: Iterable<number>) => [...bits].reduce((n, byte) => n + byte.toString(2).replaceAll('0', '').length, 0);

  const found = await cutout();
  const { photos } = JSON.parse(readFileSync(shared('cutout/cutout.json'), 'utf8')) as { photos: Record<string, string> };
  const expected = Buffer.from(photos['spathiphyllum.jpg']!, 'base64');
  // Browsers scale a photo in their own way, so a few pixels along the edge may differ.
  expect(pixels(found.map((byte, i) => byte & expected[i]!)) / pixels(found.map((byte, i) => byte | expected[i]!))).toBeGreaterThan(0.93);

  await page.goto(`/plants/${id}/look?tab=photo`);
  await page.locator('#panel button[aria-busy]').click();
  await expect(page.locator('#panel .clear')).toHaveCount(2, { timeout: 90_000 });
  const smaller = pixels(await cutout(found));
  expect(smaller).toBeLessThan(pixels(found));
  expect(smaller).toBeGreaterThan(0);
});
