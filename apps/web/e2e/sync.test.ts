import { execFileSync } from 'node:child_process';
import { expect, test, type Browser, type Page } from '@playwright/test';
import { seed } from './seed.ts';
import { FakeServer } from '../test/helpers/sync-server.ts';

// Two devices with one garden, through the pages. The API is the one of the unit tests, or, with RJP_API (its address) and
// RJP_API_ROOT (its folder, see server/tools/dev-api.sh), the real one with its database.
const API = process.env.RJP_API;
const fake = new FakeServer();

async function device(browser: Browser, hash = ''): Promise<{ page: Page; pay: () => Promise<void>; scan: (link: string) => Promise<Page> }> {
  const context = await browser.newContext({ serviceWorkers: 'block', locale: 'nl-NL', viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, permissions: ['clipboard-read', 'clipboard-write'] });
  const page = await context.newPage();
  let auth = '';
  await context.route('**/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    if (url.pathname.startsWith('/v1/billing/stripe/price')) return route.fulfill({ json: { amount: 200, currency: 'eur' } });
    if (!url.pathname.startsWith('/v1/sync/')) return route.fulfill({ status: 503, json: { error: 'not_configured' } });
    auth = (await request.headerValue('authorization')) ?? '';
    const body = request.postDataBuffer();
    const answer = await (API ? fetch : fake.fetch)(`${API ?? ''}${url.pathname}${url.search}`, {
      method: request.method(),
      headers: { Authorization: auth, 'Content-Type': (await request.headerValue('content-type')) ?? '' },
      ...(body ? { body: API || url.pathname.includes('/photos/') ? new Uint8Array(body) : body.toString() } : {})
    });
    await route.fulfill({ status: answer.status, headers: { 'Content-Type': answer.headers.get('content-type') ?? '' }, body: Buffer.from(await answer.arrayBuffer()) });
  });
  await page.goto(`/sync${hash}`);
  // SvelteKit writes the address of the first page back while it starts, so a link that opens before that gets lost.
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
  // Like a scan while the site is open: another tab of the same browser.
  const scan = async (link: string) => {
    const tab = await context.newPage();
    await tab.goto(new URL(link).pathname + new URL(link).hash);
    return tab;
  };
  const pay = async () => {
    if (!API) return void (fake.of(auth).state = 'active');
    const garden = (await (await fetch(`${API}/v1/sync/garden`, { headers: { Authorization: auth } })).json()) as { billing_ref: string };
    execFileSync('php', [`${process.env.RJP_API_ROOT}/release/src/gift.php`, garden.billing_ref, '30']);
  };
  return { page, pay, scan };
}

const idOf = (nickname: string) => `01a27998-0000-7000-8000-00000000000${nickname.length}`;
const JPEG = 'data:image/jpeg;base64,';
async function addPlant(page: Page, nickname: string): Promise<void> {
  // From a garden of its own, which the device leaves again. With a photo.
  const id = idOf(nickname);
  const jpeg = await page.evaluate(() => {
    const canvas = document.createElement('canvas');
    canvas.width = canvas.height = 40;
    canvas.getContext('2d')!.fillRect(0, 0, 40, 40);
    return canvas.toDataURL('image/jpeg');
  });
  const at = new Date().toISOString();
  const row = { created_at: at, updated_at: at, hlc: `${Date.now()}-0000-${id}` };
  const photo = id.replace('01a2', '01a3');
  await seed(page, {
    plant: [{ ...row, id, nickname, shown_as: 'framed' }],
    photo: [{ ...row, id: photo, plant_id: id, width: 40, height: 40 }]
  }, { stay: false, photos: { [photo]: Buffer.from(jpeg.slice(JPEG.length), 'base64') } });
}

test('a new device gets the plants and the photos with the plant code', async ({ browser }) => {
  test.setTimeout(90_000);
  const a = await device(browser);
  await addPlant(a.page, 'Fikkie');
  await a.page.goto('/sync');
  await expect(a.page.getByText('€ 2')).toBeVisible();
  await a.page.getByRole('button', { name: 'Maak een plantencode' }).click();
  await expect(a.page.getByRole('list', { name: 'Plantencode' }).getByRole('listitem')).toHaveCount(12);
  await a.page.getByRole('button', { name: 'Kopieer' }).click();
  const code = await a.page.evaluate(() => navigator.clipboard.readText());
  expect(code.split(' ')).toHaveLength(12);
  await a.page.getByRole('button', { name: 'Ik heb de code bewaard' }).click();
  await expect(a.page.getByRole('button', { name: /^Betaal/ })).toBeVisible();
  await a.pay();
  await a.page.reload();
  await expect(a.page.getByRole('button', { name: 'Nu bijwerken' })).toBeEnabled({ timeout: 15_000 });

  // Typed on the other device: a name with a suggestion, and the rest pasted.
  const b = await device(browser);
  await b.page.getByRole('button', { name: 'Ik heb al een code' }).click();
  const field = b.page.getByLabel('Plant 1 van 12');
  const [first = '', ...rest] = code.split(' ');
  await field.pressSequentially(first.slice(0, 4).toLowerCase());
  await b.page.locator('.suggestions').getByRole('button', { name: first, exact: true }).click();
  await b.page.getByLabel('Plant 2 van 12').fill(rest.join('\n'));
  await b.page.getByRole('button', { name: 'Koppel dit apparaat' }).click();
  await expect(b.page.getByText(/^Bijgewerkt:/)).toBeVisible({ timeout: 15_000 });
  await b.page.getByRole('link', { name: 'Mijn planten' }).click();
  await expect(b.page.getByRole('link', { name: /Fikkie/ })).toBeVisible();
  await expect(b.page.locator('.plant-photo img')).toHaveJSProperty('naturalWidth', 40);

  // A change on the second device comes to the first by itself, when it comes back to the app.
  await b.page.goto(`/plants/${idOf('Fikkie')}/look?tab=name`);
  await b.page.getByLabel('Hoe noem je hem?').fill('Bertje');
  await b.page.getByRole('button', { name: 'Opslaan' }).click();
  await b.page.goto('/');
  await expect(b.page.getByRole('link', { name: /Bertje/ })).toBeVisible();
  await expect.poll(async () => {
    await a.page.goto('/');
    await a.page.waitForTimeout(1500);
    return a.page.getByRole('link', { name: /Bertje/ }).count();
  }, { timeout: 30_000 }).toBe(1);

  // A new code: the second device is told, keeps its plants, and goes on with the link of the new one.
  await a.page.goto('/sync');
  await a.page.getByRole('button', { name: 'Maak een nieuwe code' }).click();
  await a.page.locator('.confirm').getByRole('button', { name: 'Maak een nieuwe code' }).click();
  await expect(a.page.getByRole('heading', { name: 'Je nieuwe plantencode' })).toBeVisible({ timeout: 20_000 });
  await a.page.getByRole('button', { name: 'Kopieer' }).click();
  const next = await a.page.evaluate(() => navigator.clipboard.readText());
  expect(next).not.toBe(code);
  await a.page.getByRole('button', { name: 'Ik heb de code bewaard' }).click();
  await b.page.goto('/');
  await expect(b.page.getByText('de plantencode werkt niet meer')).toBeVisible({ timeout: 15_000 });
  await expect(b.page.getByRole('link', { name: /Bertje/ })).toBeVisible();
  await b.page.goto(`/sync#${next.replaceAll(' ', '-').toLowerCase()}`);
  await b.page.getByRole('button', { name: 'Koppel dit apparaat' }).click();
  await expect(b.page.getByText(/^Bijgewerkt:/)).toBeVisible({ timeout: 15_000 });
  expect(b.page.url()).not.toContain('#');

  // Stopping leaves the plants.
  await b.page.getByRole('button', { name: 'Stop op dit apparaat' }).click();
  await b.page.locator('.confirm').getByRole('button', { name: 'Stop op dit apparaat' }).click();
  await expect(b.page.getByRole('button', { name: 'Maak een plantencode' })).toBeVisible();
  await b.page.goto('/');
  await expect(b.page.getByRole('link', { name: /Bertje/ })).toBeVisible();
});

test('a code that is not right says why', async ({ browser }) => {
  const { page } = await device(browser);
  await page.getByRole('button', { name: 'Ik heb al een code' }).click();
  await page.getByLabel('Plant 1 van 12').fill('Monstera Kaasplant ');
  await expect(page.getByRole('alert')).toContainText('Kaasplant staat niet in de lijst');
  await page.getByLabel('Plant 2 van 12').fill(Array(11).fill('Monstera').join(' '));
  await expect(page.getByRole('alert')).toContainText('Deze code klopt niet');
  await page.getByRole('button', { name: 'Haal Monstera weg' }).nth(2).click();
  await expect(page.getByLabel('Plant 3 van 12')).toBeFocused();
});

/** Hides a tab and stops it, as a phone does with a tab in the background. Headless Chromium says of every tab that it is visible. */
async function freeze(page: Page): Promise<void> {
  await page.evaluate(() => {
    Object.defineProperty(document, 'hidden', { value: true, configurable: true });
    Object.defineProperty(document, 'visibilityState', { value: 'hidden', configurable: true });
    document.dispatchEvent(new Event('visibilitychange'));
  });
  await page.waitForTimeout(1_500);
  await (await page.context().newCDPSession(page)).send('Page.setWebLifecycleState', { state: 'frozen' });
}

test('a scanned link opens with the code filled in, whatever else is open', async ({ browser }) => {
  test.setTimeout(90_000);
  const a = await device(browser);
  await addPlant(a.page, 'Fikkie');
  await a.page.goto('/sync');
  await a.page.getByRole('button', { name: 'Maak een plantencode' }).click();
  await a.page.getByRole('button', { name: 'Kopieer' }).click();
  const code = await a.page.evaluate(() => navigator.clipboard.readText());
  await a.page.getByRole('button', { name: 'Ik heb de code bewaard' }).click();
  await expect(a.page.getByRole('button', { name: /^Betaal/ })).toBeVisible();
  await a.pay();
  await a.page.reload();
  await expect(a.page.getByRole('button', { name: 'Nu bijwerken' })).toBeEnabled({ timeout: 15_000 });
  const link = `https://redjeplant.nl/sync#${code.replaceAll(' ', '-').toLowerCase()}`;

  // Nothing open yet.
  const fresh = await device(browser, new URL(link).hash);
  await expect(fresh.page.getByRole('button', { name: 'Koppel dit apparaat' })).toBeVisible();

  // The site is open already, in a tab that the phone stopped.
  const b = await device(browser);
  await expect(b.page.getByRole('button', { name: 'Ik heb al een code' })).toBeVisible();
  await freeze(b.page);
  const scanned = await b.scan(link);
  await expect(scanned.getByRole('list', { name: 'Plantencode' }).getByRole('listitem')).toHaveCount(12);
  await scanned.getByRole('button', { name: 'Koppel dit apparaat' }).click();
  await expect(scanned.getByText(/^Bijgewerkt:/)).toBeVisible({ timeout: 15_000 });

  // Once more, with this device connected and a tab that is still awake.
  const again = await b.scan(link);
  await expect(again.getByText('Dit apparaat gebruikt deze plantencode al.')).toBeVisible();
  await again.goto('/');
  await expect(again.getByRole('link', { name: /Fikkie/ })).toBeVisible();
  // The other tab goes on where it was, and knows what happened.
  await scanned.getByRole('button', { name: 'Nu bijwerken' }).click();
  await expect(scanned.getByText(/^Bijgewerkt:/)).toBeVisible({ timeout: 15_000 });
  await scanned.getByRole('button', { name: 'Stop op dit apparaat' }).click();
  await scanned.locator('.confirm').getByRole('button', { name: 'Stop op dit apparaat' }).click();
  await expect(scanned.getByRole('button', { name: 'Maak een plantencode' })).toBeVisible();
  await again.goto('/sync');
  await expect(again.getByRole('button', { name: 'Maak een plantencode' })).toBeVisible();
});

test('a new device shows a QR code, and can be removed again', async ({ browser }) => {
  test.setTimeout(90_000);
  const a = await device(browser);
  await addPlant(a.page, 'Fikkie');
  await a.page.goto('/sync');
  await a.page.getByRole('button', { name: 'Maak een plantencode' }).click();
  await a.page.getByRole('button', { name: 'Ik heb de code bewaard' }).click();
  await expect(a.page.getByRole('button', { name: /^Betaal/ })).toBeVisible();
  await a.pay();
  await a.page.reload();
  await expect(a.page.getByRole('button', { name: 'Nu bijwerken' })).toBeEnabled({ timeout: 15_000 });

  const b = await device(browser);
  await b.page.getByRole('button', { name: 'Ik heb al een code' }).click();
  const names = (page: Page) => page.getByRole('list', { name: 'Twee planten om te vergelijken' }).getByRole('listitem').allInnerTexts();
  const photo = await b.page.getByRole('img', { name: 'QR-code om dit apparaat te koppelen' }).screenshot();
  // Without a camera there is a photo. One without a QR code does nothing.
  const input = a.page.locator('dialog input[type=file]').last();
  await a.page.evaluate(() => { navigator.mediaDevices.getUserMedia = () => Promise.reject(new DOMException('', 'NotAllowedError')); });
  await a.page.getByRole('button', { name: 'Scan een QR-code' }).click();
  await expect(a.page.getByRole('alert')).toContainText('mag de camera niet gebruiken');
  await input.setInputFiles({ name: 'photo.png', mimeType: 'image/png', buffer: await a.page.screenshot() });
  await expect(a.page.getByRole('alert')).toContainText('geen QR-code');
  await input.setInputFiles({ name: 'photo.png', mimeType: 'image/png', buffer: photo });
  await expect(a.page.getByRole('heading', { name: 'Nieuw apparaat koppelen' })).toBeVisible();
  await a.page.getByRole('button', { name: 'Toch niet' }).click();

  // With one it is live: first nothing to see, then the code, off the centre and turned.
  await a.page.evaluate((src) => {
    const canvas = Object.assign(document.createElement('canvas'), { width: 1280, height: 720 });
    const context = canvas.getContext('2d')!;
    const image = Object.assign(new Image(), { src });
    const start = Date.now();
    const timer = setInterval(() => {
      context.fillStyle = '#806050';
      context.fillRect(0, 0, 1280, 720);
      if (Date.now() - start < 1000) return;
      context.save();
      context.translate(560, 200);
      context.rotate(0.2);
      context.drawImage(image, 0, 0, 340, 340);
      context.restore();
    }, 50);
    navigator.mediaDevices.getUserMedia = () => {
      const stream = canvas.captureStream();
      const [track] = stream.getTracks();
      const stop = track!.stop.bind(track);
      track!.stop = () => { clearInterval(timer); document.documentElement.dataset.camera = 'off'; stop(); };
      return Promise.resolve(stream);
    };
  }, `data:image/png;base64,${photo.toString('base64')}`);
  await a.page.getByRole('button', { name: 'Scan een QR-code' }).click();
  await expect(a.page.getByText('Richt de camera')).toBeVisible();
  await expect(a.page.getByRole('heading', { name: 'Nieuw apparaat koppelen' })).toBeVisible();
  await expect(a.page.locator('html')).toHaveAttribute('data-camera', 'off');
  expect(await names(a.page)).toEqual(await names(b.page));
  await a.page.getByRole('button', { name: 'Koppel', exact: true }).click();
  await expect(a.page.getByText('De code is verstuurd.')).toBeVisible();
  // It has no plants yet, so it connects without another question.
  await expect(b.page.getByText(/^Bijgewerkt:/)).toBeVisible({ timeout: 20_000 });
  await b.page.goto('/');
  await expect(b.page.getByRole('link', { name: /Fikkie/ })).toBeVisible();

  await a.page.getByRole('button', { name: 'Sluiten' }).click();
  await a.page.getByRole('button', { name: 'Nu bijwerken' }).click();
  const list = a.page.locator('section').filter({ hasText: 'Dit apparaat' }).first();
  await expect(list.getByRole('listitem')).toHaveCount(2);
  await expect(list.getByRole('listitem').first()).toContainText('Dit apparaat');
  await list.getByRole('button', { name: /^Verwijder/ }).click();
  await list.locator('.confirm').getByRole('button', { name: 'Verwijder' }).click();
  await expect(list.getByRole('listitem')).toHaveCount(1);
  await b.page.goto('/');
  await expect(b.page.getByText('dit apparaat is op een ander apparaat verwijderd')).toBeVisible({ timeout: 15_000 });
  await expect(b.page.getByRole('link', { name: /Fikkie/ })).toBeVisible();
  await b.page.goto('/sync');
  await expect(b.page.getByRole('button', { name: 'Maak een plantencode' })).toBeVisible();
});
