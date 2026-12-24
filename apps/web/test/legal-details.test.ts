import { render } from 'svelte/server';
import { expect, test } from 'vitest';
import LegalDetails from '../src/lib/legal/LegalDetails.svelte';
import { COMPANY_SITE } from '../src/lib/legal/legal.ts';

const details = { name: 'Voorbeeld B.V.', kvk: '00000000' };

test('the company name links to the company site in the About section, not in the footer', () => {
  const about = render(LegalDetails, { props: { details } }).body;
  const footer = render(LegalDetails, { props: { details, compact: true } }).body;
  expect(about).toContain(`href="${COMPANY_SITE}"`);
  expect(footer).not.toContain('href');
  for (const body of [about, footer]) {
    expect(body).toContain('Voorbeeld B.V.');
    expect(body).toContain('00000000');
  }
});
