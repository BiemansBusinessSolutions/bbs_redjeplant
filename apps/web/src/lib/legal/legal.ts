// The company's legal details as served by GET /v1/legal (server/site/src/Legal.php).
// The values are never in this repo or the bundle: they are fetched at runtime (charter §3.5).

/** The company's own site, which has its address (charter §3.5). */
export const COMPANY_SITE = 'https://biemansbusiness.solutions/';

export interface LegalDetails {
  name: string;
  kvk?: string;
  vat?: string;
  email?: string;
}

const MAX = 400;
const isText = (v: unknown): v is string => typeof v === 'string' && v.trim() !== '' && v.length <= MAX;

/** The details from a response body, or undefined when it is not a valid, available one. */
export function parseLegal(body: unknown): LegalDetails | undefined {
  if (typeof body !== 'object' || body === null) return undefined;
  const b = body as Record<string, unknown>;
  if (b.available !== true || !isText(b.name)) return undefined;
  const out: LegalDetails = { name: b.name };
  for (const key of ['kvk', 'vat', 'email'] as const) {
    if (b[key] === undefined) continue;
    if (!isText(b[key])) return undefined;
    out[key] = b[key];
  }
  return out;
}

/** A `mailto:` link only for something that looks like a plain e-mail address. */
export function mailto(email: string): string | undefined {
  return /^[^\s@<>()"]+@[^\s@<>()"]+\.[a-z]{2,}$/i.test(email) ? `mailto:${email}` : undefined;
}
