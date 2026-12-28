import { expect, test } from '@playwright/test';

// The menu at the bottom, the language in the header, and the mascot that shrinks into it.

test.use({ locale: 'nl-NL' });

for (const viewport of [{ width: 390, height: 740 }, { width: 1280, height: 800 }]) {
  test(`the menu stays at the bottom at ${viewport.width} px wide`, async ({ page }) => {
    await page.setViewportSize(viewport);
    await page.goto('/settings');
    const menu = page.getByRole('navigation', { name: 'Hoofdmenu' });
    const box = (await menu.boundingBox())!;
    expect(box.y + box.height).toBeGreaterThan(viewport.height - 40);
    await menu.getByRole('link', { name: 'Plantengids' }).click();
    await expect(page).toHaveURL('/search');
    await expect(menu.getByRole('link', { name: 'Plantengids' })).toHaveAttribute('aria-current', 'page');
  });
}

test('the flag opens the languages, and the choice stays', async ({ page }) => {
  await page.goto('/settings');
  await page.getByRole('button', { name: 'Taal: Nederlands' }).click();
  await page.getByRole('button', { name: 'Français' }).click();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Réglages');
  await expect(page.getByRole('button', { name: 'Deutsch' })).toBeHidden();
  await page.reload();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Réglages');
});

test('the mascot stands big beside the question and shrinks into the header', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 500 });
  await page.goto('/search');
  const mascot = page.locator('header img');
  await expect.poll(async () => (await mascot.boundingBox())!.width).toBeGreaterThan(100);
  await page.evaluate(() => scrollTo(0, 400));
  await expect.poll(async () => (await mascot.boundingBox())!.width).toBeLessThan(60);
  const bar = (await page.locator('header').boundingBox())!;
  const small = (await mascot.boundingBox())!;
  expect(small.y).toBeGreaterThanOrEqual(0);
  // The lifebuoy hangs over the edge.
  expect(small.y + small.height).toBeGreaterThan(bar.y + bar.height);
});

test('only the settings end with a line about the maker', async ({ page }) => {
  await page.goto('/search');
  await expect(page.locator('main')).toBeVisible();
  await expect(page.locator('footer')).toHaveCount(0);
  await page.goto('/settings');
  await expect(page.locator('footer')).toHaveText('Red je plant © 2026, een product van Biemans Business Solutions');
});
