import { expect, test } from '@playwright/test';

// "The soil is still wet" moves the next watering, and after twice in a row the plant's page offers another rhythm.
// Works without the plant DB: the rhythm is the reminder of a restored plant.

const DAY = 86_400_000;

test('soil that stays wet leads to a longer rhythm', async ({ page }) => {
  await page.goto('/settings');
  const id = '01a27998-0000-7000-8000-000000000001';
  const ago = (days: number) => new Date(Date.now() - days * DAY).toISOString();
  const row = (n: number) => ({ id: `${id.slice(0, -1)}${n}`, created_at: ago(20), updated_at: ago(20), hlc: `1767258000000-000${n}-${id}` });
  await page.locator('input[type=file]').setInputFiles({
    name: 'backup.json',
    mimeType: 'application/json',
    buffer: Buffer.from(JSON.stringify({
      format: 'redjeplant-export', version: 1, migrations: ['0001_init.sql', '0003_watering.sql'],
      plant: [{ ...row(1), nickname: 'Fikkie' }],
      care_event: [
        { ...row(2), plant_id: id, type: 'watered', occurred_at: ago(9) },
        { ...row(3), plant_id: id, type: 'soil_wet', occurred_at: ago(2) }
      ],
      reminder: [{ ...row(4), plant_id: id, kind: 'water', interval_days: 7, next_due_at: ago(0).slice(0, 10) }]
    }))
  });
  await page.locator('.confirm button').first().click();
  await expect(page.locator('.confirm')).toHaveCount(0);
  await page.goto(`/plants/${id}`);

  const wet = page.locator('.row.wet button').nth(1);
  await expect(page.locator('.offer')).toHaveCount(0);
  await wet.click();
  await expect(wet).toHaveCount(0);
  await expect(page.locator('.next strong')).toContainText('2');
  await page.locator('.offer .button').first().click();
  await expect(page.locator('.offer')).toHaveCount(0);
  await expect(page.locator('.interval input')).toHaveValue('9');

  await page.reload();
  await expect(page.locator('.interval input')).toHaveValue('9');
  await expect(page.locator('.offer')).toHaveCount(0);

  // Yesterday it did get water: added to the care log afterwards, it counts from that day.
  const log = page.locator('section').filter({ has: page.locator('#history') });
  const dialog = page.locator('dialog');
  await log.locator('.icon-button').click();
  const when = dialog.locator('input[type=datetime-local]');
  const yesterday = await when.inputValue();
  await when.fill('2099-01-01T09:00');
  await dialog.locator('.button').first().click();
  await expect(dialog).toBeVisible();
  await when.fill(yesterday);
  await dialog.locator('.button').first().click();
  await expect(dialog).toBeHidden();
  await expect(page.locator('.next strong')).toContainText('8');
  await expect(page.locator('.history li')).toHaveCount(4);
});
