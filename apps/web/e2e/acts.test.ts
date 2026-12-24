import { expect, test } from '@playwright/test';

// What the drawing shows after a tap, and legs that swing with the page. Works without the plant DB.

const ids = Array.from({ length: 12 }, (_, i) => `01a27998-0000-7000-8000-0000000000${String(i + 10)}`);

test.beforeEach(async ({ page }) => {
  await page.goto('/settings');
  const record = { created_at: '2026-01-01T09:00:00.000Z', updated_at: '2026-01-01T09:00:00.000Z' };
  await page.locator('input[type=file]').setInputFiles({
    name: 'backup.json',
    mimeType: 'application/json',
    buffer: Buffer.from(JSON.stringify({
      format: 'redjeplant-export', version: 1, migrations: ['0001_init.sql'],
      plant: ids.map((id, i) => ({ id, nickname: `Fikkie ${i}`, ...record, hlc: `1767258000000-0001-${id}` }))
    }))
  });
  await page.locator('.confirm button').first().click();
  await expect(page.locator('.confirm')).toHaveCount(0);
});

test('watering shows on the plant, once', async ({ page }) => {
  await page.goto('/');
  const plant = page.locator('.plants li', { hasText: 'Fikkie 3' });
  await expect(plant.locator('svg .face')).toHaveCount(1);
  await plant.getByRole('button').click();
  await expect(plant.locator('svg.acting')).toBeVisible();
  await expect(page.locator('svg.acting')).toHaveCount(1);
  await expect(page.locator('svg.acting')).toHaveCount(0, { timeout: 8000 });
});

test('undoing stops it', async ({ page }) => {
  await page.goto(`/plants/${ids[0]}`);
  await page.locator('.now .button').first().click();
  await expect(page.locator('svg.acting')).toBeVisible();
  await page.locator('.toast button').first().click();
  await expect(page.locator('svg.acting')).toHaveCount(0, { timeout: 1000 });
});

test('the legs swing when the page scrolls, and come to rest', async ({ page }) => {
  await page.goto('/');
  const thigh = page.locator('.plants .thigh').first();
  await expect(thigh).toHaveAttribute('transform', 'rotate(13)');
  await page.mouse.move(400, 400);
  await page.mouse.wheel(0, 300);
  await expect(thigh).not.toHaveAttribute('transform', /^rotate\(13(\.\d)?\)$/);
  await expect(thigh).toHaveAttribute('transform', /^rotate\(1[23](\.\d)?\)$/, { timeout: 8000 });
});

test('with reduced motion nothing moves', async ({ page }) => {
  await page.emulateMedia({ reducedMotion: 'reduce' });
  await page.goto(`/plants/${ids[0]}`);
  await page.locator('.now .button').first().click();
  await expect(page.locator('.toast')).toBeVisible();
  await expect(page.locator('svg.acting')).toHaveCount(0);
});
