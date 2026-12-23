import { expect, test } from '@playwright/test';

// Choosing a pot is saved at once and is still there after a reload. Works without the plant DB.

test('a chosen pot and size stay', async ({ page }) => {
  // Without the plant DB there is no guide to add a plant from, so restore a backup with one in it.
  await page.goto('/settings');
  const record = { created_at: '2026-01-01T09:00:00.000Z', updated_at: '2026-01-01T09:00:00.000Z' };
  const id = '01a27998-0000-7000-8000-000000000001';
  await page.locator('input[type=file]').setInputFiles({
    name: 'backup.json',
    mimeType: 'application/json',
    // Made before pots could be chosen: no such columns.
    buffer: Buffer.from(JSON.stringify({
      format: 'redjeplant-export', version: 1, migrations: ['0001_init.sql'],
      plant: [{ id, nickname: 'Fikkie', ...record, hlc: `1767258000000-0001-${id}` }]
    }))
  });
  await page.locator('.confirm button').first().click();
  await expect(page.locator('.confirm')).toHaveCount(0);
  await page.goto(`/plants/${id}`);

  await page.locator(`a[href="/plants/${id}/look"]`).click();
  await page.locator('.swatch input').nth(5).press('Space');
  await expect(page.locator('.swatch input').nth(5)).toBeChecked();
  await page.locator('#tab-pot').press('ArrowRight');
  await expect(page.locator('#tab-size')).toBeFocused();
  await page.locator('.chip input').nth(2).press('Space');
  await page.locator('#height').press('ArrowRight');
  await page.locator('input[name=light]').nth(4).press('Space');

  await page.reload();
  await expect(page.locator('.swatch input').nth(5)).toBeChecked();
  await page.locator('#tab-size').click();
  await expect(page.locator('.chip input').nth(2)).toBeChecked();
  await expect(page.locator('#height')).toHaveValue('45');
  await expect(page.locator('input[name=light]').nth(4)).toBeChecked();
});
