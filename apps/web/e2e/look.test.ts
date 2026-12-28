import { expect, test } from '@playwright/test';
import { seed } from './seed.ts';

// Choosing a pot is saved at once and is still there after a reload. Works without the plant DB.

test('a chosen pot and size stay', async ({ page }) => {
  // Without the plant DB there is no guide to add a plant from.
  const record = { created_at: '2026-01-01T09:00:00.000Z', updated_at: '2026-01-01T09:00:00.000Z' };
  const id = '01a27998-0000-7000-8000-000000000001';
  await seed(page, {
    plant: [{ id, nickname: 'Fikkie', ...record, hlc: `1767258000000-0001-${id}` }]
  });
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
