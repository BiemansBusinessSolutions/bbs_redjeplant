import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';

// Google Play and the App Store link to /privacy.html, so it must stay a complete page without JavaScript.
const html = readFileSync(new URL('../static/privacy.html', import.meta.url), 'utf8');

describe('privacy policy page', () => {
  it('is a labelled, script-free page in Dutch and English', () => {
    expect(html).toMatch(/<title>.*Privacy policy.*Red je plant<\/title>/);
    expect(html).toContain('<section id="nl">');
    expect(html).toContain('<section id="en" lang="en">');
    expect(html).not.toMatch(/<script/i);
  });

  it('has the same sections, companies and contact address in both languages', () => {
    const [nl = '', en = ''] = html.split('<section id="nl">')[1]?.split('<section id="en" lang="en">') ?? [];
    const count = (text: string, part: string) => text.split(part).length - 1;
    for (const part of ['<h2>', '<p>', '<li>', 'mailto:info@redjeplant.nl', 'Infomaniak', 'Cloudflare', 'GitHub']) {
      expect(count(nl, part), part).toBeGreaterThan(0);
      expect(count(en, part), part).toBe(count(nl, part));
    }
  });
});
