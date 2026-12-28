import { expect, test } from '@playwright/test';
import { builtPlantDb } from '../test/helpers/plantdb.ts';

// The wrong plant was added: another species, and everything that was logged stays.
test.use({ serviceWorkers: 'block', locale: 'nl-NL' });
test.setTimeout(90_000); // The first test builds the plant DB.
test.use({ actionTimeout: 10_000 });

test('changes the species of a plant and keeps its care log', async ({ page }) => {
  const { bytes, manifest } = builtPlantDb();
  await page.route('**/data/plant-db/manifest.json', (route) => route.fulfill({ json: { ...manifest, url: '/data/plant-db/test.db' } }));
  await page.route('**/data/plant-db/test.db', (route) => route.fulfill({ body: Buffer.from(bytes), contentType: 'application/vnd.sqlite3' }));

  await page.goto('/search?q=monstera deliciosa');
  await page.locator('main a[href^="/species/"]').first().click();
  await page.getByRole('button', { name: 'Deze heb ik' }).click();
  await expect(page.locator('.latin')).toContainText('Monstera deliciosa');
  await page.getByRole('button', { name: 'Water gegeven' }).click();
  await expect(page.locator('.history li')).toHaveCount(1);
  await page.locator('.reminder input[type=checkbox]').first().check();
  await expect(page.locator('.reminder input[type=number]').first()).toHaveValue('7');

  await page.getByRole('link', { name: 'Plant aanpassen' }).click();
  await page.locator('#tab-name').click();
  await expect(page.locator('.drawings li')).toHaveCount(0);
  const search = page.getByRole('searchbox', { name: 'Is het toch een andere plant?' });
  await search.fill('dracaena trifasciata');
  await page.locator('.drawings button').first().click();
  await expect(page.locator('.species [role=status]')).not.toContainText('Gatenplant');
  await page.getByRole('link', { name: 'Terug naar je plant' }).click();
  await expect(page.locator('.latin')).toContainText('Dracaena trifasciata');
  await expect(page.locator('.history li')).toHaveCount(1);
  await expect(page.locator('.reminder input[type=number]').first()).toHaveValue('14');

  // Pressed the wrong one: back to what it was.
  await page.getByRole('link', { name: 'Plant aanpassen' }).click();
  await page.locator('#tab-name').click();
  await search.fill('hedera helix');
  await page.locator('.drawings button').first().click();
  await page.getByRole('button', { name: /^Terug naar (?!je plant)/ }).click();
  await expect(page.getByRole('button', { name: /^Terug naar (?!je plant)/ })).toHaveCount(0);
  await page.reload();
  await page.getByRole('link', { name: 'Terug naar je plant' }).click();
  await expect(page.locator('.latin')).toContainText('Dracaena trifasciata');
  await expect(page.locator('.history li')).toHaveCount(1);
  await expect(page.locator('.reminder input[type=number]').first()).toHaveValue('14');
});
