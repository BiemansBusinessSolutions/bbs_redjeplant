import { render } from 'svelte/server';
import { expect, test } from 'vitest';
import LegalDetails from '../src/lib/legal/LegalDetails.svelte';

const details = { name: 'Voorbeeld B.V.', kvk: '00000000', address: ['Voorbeeldstraat 1', '0000 AA Voorbeeldstad'] };

test('the About section shows the address, the footer does not', () => {
  const about = render(LegalDetails, { props: { details } }).body;
  const footer = render(LegalDetails, { props: { details, compact: true } }).body;
  for (const line of details.address) {
    expect(about).toContain(line);
    expect(footer).not.toContain(line);
  }
  expect(footer).toContain('Voorbeeld B.V.');
  expect(footer).toContain('00000000');
});
