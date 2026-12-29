import { expect, test } from '@playwright/test';
import { builtPlantDb } from '../test/helpers/plantdb.ts';

// The photos of a plant, and Back from the page of a plant to where people came from.
test.use({ serviceWorkers: 'block', locale: 'nl-NL' });

test.setTimeout(90_000); // The first test builds the plant DB.
const SVG = '<svg xmlns="http://www.w3.org/2000/svg" width="4" height="3"/>';

test.beforeEach(async ({ page }) => {
  const { bytes, manifest } = builtPlantDb();
  await page.route('**/data/plant-db/manifest.json', (route) => route.fulfill({ json: { ...manifest, url: '/data/plant-db/test.db' } }));
  await page.route('**/data/plant-db/test.db', (route) => route.fulfill({ body: Buffer.from(bytes), contentType: 'application/vnd.sqlite3' }));
  await page.route(/\/data\/(gallery|plant-images)\//, (route) => route.fulfill({ body: SVG, contentType: 'image/svg+xml' }));
  await page.route('**/v1/gallery/scores/*', (route) => route.fulfill({ json: { scores: {} } }));
});

test('likes a photo, takes it back, and shows the most liked photo first', async ({ page }) => {
  const votes: { photo: string; voter: string; vote: number }[] = [];
  let status = 200;
  await page.route('**/v1/gallery/votes/*', async (route) => {
    const answer = { status, json: {} };
    votes.push({ photo: route.request().url().split('/').pop()!, ...route.request().postDataJSON() });
    // Slow, so that the reload below comes before the answer. Nobody is there to take it then.
    await new Promise((resolve) => setTimeout(resolve, 500));
    await route.fulfill(answer).catch(() => {});
  });
  await page.goto('/search?q=gatenplant');
  await page.locator('main a[href^="/species/"]').first().click();
  await page.getByRole('link', { name: "Foto's" }).click();
  await expect(page).toHaveURL(/\/species\/[^/]+\/photos$/);
  const photos = page.locator('.gallery img');
  await expect(photos.first()).toHaveAttribute('src', /^\/data\/plant-images\//);
  expect(await photos.count()).toBeGreaterThan(3);

  const last = page.locator('.gallery > div').last().locator('figure').last();
  const src = (await last.locator('img').getAttribute('src'))!;
  const like = last.getByRole('button', { name: 'Mooie foto', exact: true });
  await like.click();
  await expect(like).toHaveAttribute('aria-pressed', 'true');
  await expect.poll(() => votes.map((v) => v.vote)).toEqual([1]);

  await page.route('**/v1/gallery/scores/*', (route) => route.fulfill({ json: { scores: { [votes[0]!.photo]: 1 } } }));
  await page.reload();
  await expect(photos.first()).toHaveAttribute('src', src);
  const first = page.locator('.gallery figure').first().getByRole('button', { name: 'Mooie foto', exact: true });
  await expect(first).toHaveAttribute('aria-pressed', 'true');
  await first.click();
  await expect(first).toHaveAttribute('aria-pressed', 'false');
  await expect.poll(() => votes.map((v) => v.vote)).toEqual([1, 0]);
  expect(votes[1]!.voter).toBe(votes[0]!.voter);

  status = 429;
  await first.click();
  await expect(page.getByRole('status')).toHaveText('Dat ging mis. Probeer het nog eens.');
  await expect(first).toHaveAttribute('aria-pressed', 'false');
});

test('enlarges a photo with its maker and licence', async ({ page }) => {
  await page.goto('/search?q=gatenplant');
  await page.locator('main a[href^="/species/"]').first().click();
  await page.getByRole('link', { name: "Foto's" }).click();
  await page.getByRole('button', { name: 'Foto vergroten' }).nth(1).click();
  await expect(page.getByRole('dialog').locator('img')).toHaveAttribute('src', /-l\.jpe?g$/);
  await expect(page.getByRole('dialog').getByRole('link').last()).toHaveAttribute('href', /creativecommons\.org/);
  await page.getByRole('button', { name: 'Foto sluiten' }).click();
  await expect(page.getByRole('dialog')).toBeHidden();
});

test('Back from the guide goes to the plant of your own that it was opened from', async ({ page }) => {
  await page.goto('/search?q=gatenplant');
  await page.locator('main a[href^="/species/"]').first().click();
  await page.getByRole('button', { name: 'Deze heb ik' }).click();
  await expect(page).toHaveURL(/\/plants\/[^/]+$/);
  const plant = page.url();
  await page.locator('a[href^="/species/"]').first().click();
  await expect(page).toHaveURL(/\/species\//);
  // Also after a look at the photos and at the plant check.
  await page.getByRole('link', { name: "Foto's" }).click();
  await expect(page).toHaveURL(/\/photos$/);
  await page.locator('a.back').click();
  await page.getByRole('link', { name: 'Red mij' }).click();
  await expect(page).toHaveURL(/\/check\//);
  await page.locator('a.back').click();
  await expect(page).toHaveURL(/\/species\/[^/]+$/);
  await page.locator('a.back').click();
  await expect(page).toHaveURL(plant);
});
