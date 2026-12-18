import { expect, test } from '@playwright/test';

// A deep link opened offline gets the service worker's cached app shell. Its asset URLs must resolve from the
// site root, not from the route (`/species/_app/...`), or the page stays blank.
for (const path of ['/species/1', '/plants/1']) {
  test(`offline deep link ${path} renders the app shell`, async ({ page, context }) => {
    await page.goto('/');
    await page.evaluate(() => navigator.serviceWorker.ready.then(() => undefined));

    const misrouted: string[] = [];
    page.on('request', (request) => {
      const { pathname } = new URL(request.url());
      if (pathname.includes('/_app/') && !pathname.startsWith('/_app/')) misrouted.push(pathname);
    });

    await context.setOffline(true);
    await page.goto(path);

    await expect(page.locator('a[href="/search"]').first()).toBeVisible();
    // The layout stylesheet applied: the app root is not unstyled.
    const stylesheets = await page.evaluate(() => document.styleSheets.length);
    expect(stylesheets).toBeGreaterThan(0);
    expect(misrouted).toEqual([]);
  });
}
