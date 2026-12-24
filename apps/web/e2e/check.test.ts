import { expect, test } from '@playwright/test';
import { builtPlantDb } from '../test/helpers/plantdb.ts';

// The plant check from the guide: tiles, questions, advice, Back, and adding the plant at the end.
test.use({ serviceWorkers: 'block', locale: 'nl-NL' });

test.beforeEach(async ({ page }) => {
  const { bytes, manifest } = builtPlantDb();
  await page.clock.setFixedTime(new Date('2026-06-15T10:00:00'));
  await page.route('**/data/plant-db/manifest.json', (route) => route.fulfill({ json: { ...manifest, url: '/data/plant-db/test.db' } }));
  await page.route('**/data/plant-db/test.db', (route) => route.fulfill({ body: Buffer.from(bytes), contentType: 'application/vnd.sqlite3' }));
});

test('a wet calathea', async ({ page }) => {
  await page.goto('/search?q=calathea+orbifolia');
  await page.locator('main a[href^="/species/"]').first().click();
  await page.getByRole('link', { name: 'Red mij' }).click();
  await page.getByRole('button', { name: 'Gele bladeren' }).click();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Hoe voelt de grond?');
  await expect(page.getByRole('heading', { level: 1 })).toBeFocused();
  await page.getByRole('button', { name: 'Droog' }).click();
  await expect(page.getByRole('heading', { level: 1 })).not.toHaveText('Hoe voelt de grond?');
  await page.goBack();
  await page.getByRole('button', { name: 'Nat', exact: true }).click();
  await page.getByRole('button', { name: 'Nee, niets' }).click();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Je calathea orbifolia krijgt waarschijnlijk te veel water.');

  await page.getByRole('button', { name: 'Deze heb ik' }).click();
  await expect(page).toHaveURL(/\/plants\//);
  await page.getByRole('link', { name: 'Red mij' }).click();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Wat zie je?');
  await expect(page).toHaveURL(/\/check\/.*\?plant=/);
});

test('two weeks later: what did not help is not advised again, and what the app knows is not asked', async ({ page }) => {
  const heading = page.getByRole('heading', { level: 1 });
  await page.goto('/search?q=calathea+orbifolia');
  await page.locator('main a[href^="/species/"]').first().click();
  await page.getByRole('link', { name: 'Red mij' }).click();
  await page.getByRole('button', { name: 'Gele bladeren' }).click();
  await page.getByRole('button', { name: 'Nat', exact: true }).click();
  await page.getByRole('button', { name: 'Nee, niets' }).click();
  await page.getByRole('button', { name: 'Deze heb ik' }).click();
  await expect(page.locator('.history')).toContainText('Gele bladeren');
  await expect(page.locator('.history')).toContainText('Te veel water');

  await page.clock.setFixedTime(new Date('2026-06-30T10:00:00'));
  await page.goto('/');
  await page.getByRole('link', { name: /Hoe gaat het nu/ }).click();
  await expect(page.getByRole('heading', { name: 'Komen er nog nieuwe gele bladeren bij?' })).toBeInViewport();
  await page.getByRole('button', { name: 'Iets anders gedaan?' }).click();
  await page.getByRole('button', { name: 'Verplaatst', exact: true }).click();
  await page.getByRole('button', { name: 'Ja', exact: true }).click();
  await expect(heading).toHaveText('Hoe voelt de grond?');
  await page.getByRole('button', { name: 'Vochtig' }).click();
  await page.getByRole('button', { name: 'Nee, niets' }).click();
  await expect(heading).toHaveText('Hoeveel licht krijgt de plant?');
  await page.locator('.answers button').nth(1).click();
  await expect(heading).toHaveText('Misschien is het iets anders');
  await expect(page.locator('.advice')).not.toContainText('Geef pas weer water');
  await expect(page.locator('.earlier')).toContainText('Te veel water, hielp niet');
  await expect(page.getByRole('heading', { name: 'Dit wist de app al' })).toBeVisible();

  await page.getByRole('link', { name: 'Terug naar je plant' }).click();
  await expect(page.locator('.history li')).toHaveCount(3);
  await expect(page.getByRole('heading', { name: 'Komen er nog nieuwe gele bladeren bij?' })).toBeHidden();
});
