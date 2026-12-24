// Makes the images for Google Play in store/: the feature graphic per language, the icon, and the phone screenshots.
//   ./gradlew :app:testDebugUnitTest --tests '*ScreenshotTest*store*'   (first: the screenshots)
//   node scripts/store-images.mjs                                      (needs Playwright's Chromium)
import { copyFileSync, mkdirSync, readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

const root = fileURLToPath(new URL('../', import.meta.url));
const { drawPlant } = await import('../../web/src/lib/draw/plant.ts');
const { POTS, recipeFor } = await import('../../web/src/lib/draw/species.ts');
const { chromium } = createRequire(import.meta.url)('playwright');

const SCREENS = ['6-plants', 'b-photo-papaver', 'c-check-1', 'c-check-4-advice', '4-species', '8-look-1-pot', '1-start'];
const TITLES = { nl: 'Hoe heet<br>je plant?', en: 'What is your<br>plant called?', fr: 'Comment<br>s’appelle<br>ta plante ?', de: 'Wie heißt<br>deine Pflanze?' };
const font = readFileSync(`${root}app/src/main/res/font/rethink_sans_extrabold.ttf`).toString('base64');
const plant = (species, pot, left, width) =>
  `<svg viewBox="0 0 300 400" style="left:${left}px;width:${width}px">${drawPlant(recipeFor(species), pot)}</svg>`;

const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 1024, height: 500 } });
for (const [lang, title] of Object.entries(TITLES)) {
  const out = `${root}store/${lang}`;
  mkdirSync(out, { recursive: true });
  await page.setContent(`<style>
    @font-face { font-family: R; font-weight: 800; src: url(data:font/ttf;base64,${font}); }
    body { margin: 0; height: 500px; position: relative; overflow: hidden; background: linear-gradient(#E4DAFA 392px, #CBB9F0 392px); color: #2A1240; font: 800 78px/0.98 R; letter-spacing: -0.05em; }
    h1 { position: absolute; margin: 0; left: 56px; top: 66px; font: inherit; }
    svg { position: absolute; bottom: 26px; overflow: visible; }
  </style><h1>${title}</h1>
  ${plant('Dracaena trifasciata', { pot: POTS[1], potShape: 1 }, 470, 215)}
  ${plant('Curio rowleyanus', { pot: POTS[1], potShape: 0 }, 800, 190)}
  ${plant('Monstera deliciosa', { pot: POTS[0], potShape: 0 }, 600, 265)}`);
  await page.evaluate(() => document.fonts.ready);
  await page.screenshot({ path: `${out}/feature-graphic.png` });
  SCREENS.forEach((name, i) => copyFileSync(`${root}app/build/screenshots/${lang}-notnight-store/${name}.png`, `${out}/phone-${i + 1}.png`));
}
await browser.close();
copyFileSync(`${root}../web/static/icons/icon-maskable-512.png`, `${root}store/icon-512.png`);
