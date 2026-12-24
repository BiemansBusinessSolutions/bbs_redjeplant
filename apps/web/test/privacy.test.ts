import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { LANGUAGES } from '../src/lib/i18n/core.ts';

// Google Play and the App Store link to /privacy.html, so it must stay a complete page without JavaScript.
const html = readFileSync(new URL('../static/privacy.html', import.meta.url), 'utf8');

describe('privacy policy page', () => {
  it('is a labelled, script-free page in every language', () => {
    expect(html).toMatch(/<title>.*Privacy policy.*Red je plant<\/title>/);
    expect(html.match(/<section id="\w+"/g)).toEqual(LANGUAGES.map((lang) => `<section id="${lang}"`));
    for (const lang of LANGUAGES) expect(html).toContain(`<a href="#${lang}"`);
    expect(html).not.toMatch(/<script/i);
  });

  it('has the same sections, companies and contact address in every language', () => {
    const [nl = '', ...others] = html.split(/<section id="\w+"/).slice(1);
    expect(others).toHaveLength(LANGUAGES.length - 1);
    const count = (text: string, part: string) => text.split(part).length - 1;
    for (const part of ['<h2>', '<p>', '<li>', 'mailto:info@redjeplant.nl', 'Infomaniak', 'Cloudflare', 'GitHub']) {
      expect(count(nl, part), part).toBeGreaterThan(0);
      for (const other of others) expect(count(other, part), part).toBe(count(nl, part));
    }
  });
});
