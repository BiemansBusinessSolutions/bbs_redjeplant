import { expect, test, type Page } from '@playwright/test';

// A photo of a plant of your own: chosen, shown on the shelf, saved in a backup and put back. Works without the plant DB.

const id = '01a27998-0000-7000-8000-000000000001';

async function restore(page: Page, buffer: Buffer): Promise<void> {
  await page.goto('/settings');
  await page.locator('input[type=file]').setInputFiles({ name: 'backup.json', mimeType: 'application/json', buffer });
  await page.locator('.confirm button').first().click();
  await expect(page.locator('.confirm')).toHaveCount(0);
}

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

test('a photo of your own plant is on the shelf and in the backup', async ({ page, browser }) => {
  await page.goto('/settings');
  const record = { created_at: '2026-01-01T09:00:00.000Z', updated_at: '2026-01-01T09:00:00.000Z' };
  await restore(page, Buffer.from(JSON.stringify({
    format: 'redjeplant-export', version: 1, migrations: ['0001_init.sql'],
    plant: [{ id, nickname: 'Fikkie', ...record, hlc: `1767258000000-0001-${id}` }]
  })));

  await page.goto(`/plants/${id}/look?tab=photo`);
  await page.locator('.photo input').last().setInputFiles({ name: 'notes.txt', mimeType: 'text/plain', buffer: Buffer.from('no picture') });
  await expect(page.getByRole('alert')).toBeVisible();
  await page.locator('.photo input').last().setInputFiles({ name: 'plant.png', mimeType: 'image/png', buffer: await photo(page) });
  const framed = page.locator('.plantstage .plant-photo img');
  await expect(framed).toBeVisible();
  await expect.poll(() => framed.evaluate((img: HTMLImageElement) => [img.naturalWidth, img.naturalHeight])).toEqual([768, 1024]);

  await page.locator('input[name=shown]').last().press('Space');
  await expect(framed).toHaveCount(0);
  await page.locator('input[name=shown]').first().press('Space');
  await expect(framed).toBeVisible();

  // Deleting it can be undone.
  await page.locator('#panel .clear').click();
  await expect(framed).toHaveCount(0);
  await page.locator('#panel .clear').click();
  await expect(framed).toBeVisible();

  await page.goto('/');
  await expect(page.locator('.plants .plant-photo img')).toBeVisible();

  await page.goto('/settings');
  const [download] = await Promise.all([page.waitForEvent('download'), page.locator('.actions button').first().click()]);
  const chunks: Buffer[] = [];
  for await (const chunk of await download.createReadStream()) chunks.push(chunk as Buffer);

  const other = await (await browser.newContext({ baseURL: new URL(page.url()).origin })).newPage();
  await restore(other, Buffer.concat(chunks));
  await other.goto(`/plants/${id}`);
  await expect(other.locator('.plantstage .plant-photo img')).toBeVisible();
});
