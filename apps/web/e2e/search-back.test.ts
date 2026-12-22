import { expect, test } from '@playwright/test';

// Leaving the search screen must not lose the query: a wrong tap should cost one Back, not a retyped search.
// These tests do not need the plant DB, so they run without results; the query itself is what must survive.

test('browser Back from a species page restores the search query', async ({ page }) => {
  await page.goto('/search');
  await page.getByRole('searchbox').fill('monstera');
  await expect(page).toHaveURL(/\/search\?q=monstera$/);

  await page.goto('/species/1');
  await page.goBack();

  await expect(page).toHaveURL(/\/search\?q=monstera$/);
  await expect(page.getByRole('searchbox')).toHaveValue('monstera');
});

test('the back link and the Search tab return to the last search', async ({ page }) => {
  await page.goto('/search');
  await page.getByRole('searchbox').fill('ficus');
  // Navigate away straight away: the query is remembered without waiting for the debounce.
  await page.goto('/species/1');

  await expect(page.locator('a.back')).toHaveAttribute('href', '/search?q=ficus');
  await expect(page.locator('nav a').nth(1)).toHaveAttribute('href', '/search?q=ficus');

  await page.locator('a.back').click();
  await expect(page).toHaveURL(/\/search\?q=ficus$/);
  await expect(page.getByRole('searchbox')).toHaveValue('ficus');
});

test('the back link after an in-app visit from search is a history Back', async ({ page }) => {
  await page.goto('/search');
  await page.getByRole('searchbox').fill('aloe');
  await expect(page).toHaveURL(/\/search\?q=aloe$/);
  // Client-side navigation, as a tap on a result would do.
  await page.evaluate(() => {
    const a = document.createElement('a');
    a.href = '/species/1';
    document.body.append(a);
    a.click();
  });
  await expect(page).toHaveURL(/\/species\/1$/);
  const length = await page.evaluate(() => history.length);

  await page.locator('a.back').click();
  await expect(page).toHaveURL(/\/search\?q=aloe$/);
  await expect(page.getByRole('searchbox')).toHaveValue('aloe');
  // Went back rather than pushing a new entry.
  expect(await page.evaluate(() => history.length)).toBe(length);
});

test('filters are part of the search that Back and the Search tab restore', async ({ page }) => {
  await page.goto('/search');
  const filter = page.locator('.filters button').first();
  await filter.click();
  await expect(filter).toHaveAttribute('aria-pressed', 'true');
  await expect(page).toHaveURL(/\/search\?f=indoor$/);

  await page.goto('/species/1');
  await expect(page.locator('nav a').nth(1)).toHaveAttribute('href', '/search?f=indoor');
  await page.locator('a.back').click();
  await expect(page.locator('.filters button').first()).toHaveAttribute('aria-pressed', 'true');
});

test('the back link returns to what was typed on the start screen', async ({ page }) => {
  await page.goto('/');
  await page.getByRole('searchbox').fill('hortensia');
  await expect(page).toHaveURL(/\/\?q=hortensia$/);
  await page.evaluate(() => {
    const a = document.createElement('a');
    a.href = '/species/1';
    document.body.append(a);
    a.click();
  });
  await expect(page).toHaveURL(/\/species\/1$/);

  await page.locator('a.back').click();
  await expect(page).toHaveURL(/\/\?q=hortensia$/);
  await expect(page.getByRole('searchbox')).toHaveValue('hortensia');
});

test('the start page shows drawn plants before the plant data is there', async ({ page }) => {
  await page.goto('/');
  await expect(page.locator('.drawn svg')).toHaveCount(3);
});
