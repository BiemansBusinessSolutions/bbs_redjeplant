import { expect, test } from '@playwright/test';

test('scrolling and the row of steps both move through the costs', async ({ page }) => {
  await page.goto('/costs');
  const steps = page.locator('.stage nav button');
  await expect(steps).toHaveCount(8);
  await expect(steps.first()).toHaveAttribute('aria-current', 'step');

  await steps.nth(2).click();
  await expect(steps.nth(2)).toHaveAttribute('aria-current', 'step');
  // How someone pays decides who takes a part.
  const drawing = page.locator('.scene');
  const before = await drawing.locator('text').first().textContent();
  await page.locator('.routes button').nth(1).click();
  await expect(drawing.locator('text').first()).not.toHaveText(before!);

  await page.evaluate(() => window.scrollTo(0, document.body.scrollHeight));
  await expect(steps.last()).toHaveAttribute('aria-current', 'step');
});

test('with reduced motion it is an ordinary page with every text', async ({ page }) => {
  await page.emulateMedia({ reducedMotion: 'reduce' });
  await page.goto('/costs');
  await expect(page.locator('.story')).toHaveCount(0);
  await expect(page.locator('.still section')).toHaveCount(8);
});
