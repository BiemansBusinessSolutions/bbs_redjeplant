import { describe, expect, it } from 'vitest';
import { isStripe, money, Pay, PayError, subscription, view, type Subscription } from '../src/lib/sync/pay.ts';

const NONE = { state: 'none', provider: null, until: null, renews: false, kept_until: null } as const;
const ACTIVE = { state: 'active', provider: 'stripe', until: '2027-01-24T00:00:00Z', renews: true, kept_until: null } as const;

/** Answers in turn, and remembers what was asked. */
function server(...answers: (readonly [number, unknown] | Error)[]) {
  const asked: { url: string; init: RequestInit }[] = [];
  const pay = new Pay((async (url: string, init: RequestInit) => {
    asked.push({ url, init });
    const next = answers.shift();
    if (next === undefined) throw new Error('not expected');
    if (next instanceof Error) throw next;
    return new Response(typeof next[1] === 'string' ? next[1] : JSON.stringify(next[1]), { status: next[0] });
  }) as typeof fetch);
  return { pay, asked };
}
const code = (p: Promise<unknown>) => p.then(() => 'ok', (e: unknown) => (e instanceof PayError ? e.code : e));

describe('paying for sync', () => {
  it('asks for a payment page with the token in the header, not in the address', async () => {
    const { pay, asked } = server([200, { url: 'https://checkout.stripe.com/c/pay/x' }]);
    expect(await pay.checkout('rjp1.a.b', 'nl')).toBe('https://checkout.stripe.com/c/pay/x');
    expect(asked[0]?.url).toBe('/v1/billing/stripe/checkout');
    expect(asked[0]?.init.headers).toMatchObject({ Authorization: 'Bearer rjp1.a.b' });
    expect(asked[0]?.init.body).toBe('{"language":"nl"}');
  });

  it('only leaves for pages of Stripe', async () => {
    for (const url of ['http://checkout.stripe.com/x', 'https://stripe.com.evil.example/x', 'https://evilstripe.com/', 'javascript:alert(1)', undefined]) {
      expect(isStripe(url)).toBe(false);
      expect(await code(server([200, { url }]).pay.portal('t', 'nl'))).toBe('offline');
    }
  });

  it('passes on the error code of the server, and calls anything unreadable offline', async () => {
    expect(await code(server([409, { error: 'has_subscription' }]).pay.checkout('t', 'nl'))).toBe('has_subscription');
    expect(await code(server([502, '<html>']).pay.price())).toBe('offline');
    expect(await code(server(new TypeError('network'), new TypeError('network')).pay.price())).toBe('offline');
    expect(await code(server([200, { amount: 0, currency: 'eur' }]).pay.price())).toBe('offline');
  });

  it('repeats a call whose connection was closed', async () => {
    const { pay, asked } = server(new TypeError('closed'), [200, { url: 'https://checkout.stripe.com/x' }]);
    expect(await pay.checkout('t', 'nl')).toBe('https://checkout.stripe.com/x');
    expect(asked[1]).toEqual(asked[0]);
  });

  it('keeps asking after a payment until it is in', async () => {
    const { pay, asked } = server(
      [200, { subscription: NONE, withdraw_until: null }],
      new TypeError('network'),
      new TypeError('network'),
      [200, { subscription: ACTIVE, withdraw_until: '2027-01-08T00:00:00Z' }]
    );
    expect(await pay.settled('t', [0, 0, 0])).toEqual({ subscription: ACTIVE, withdrawUntil: '2027-01-08T00:00:00Z' });
    expect(asked).toHaveLength(4);
  });

  it('stops asking in the end, and at once when the garden is gone', async () => {
    const slow = server([200, { subscription: NONE }], [200, { subscription: NONE }]);
    expect((await slow.pay.settled('t', [0])).subscription.state).toBe('none');
    const gone = server([401, { error: 'unknown_garden' }]);
    expect(await code(gone.pay.settled('t', [0, 0]))).toBe('unknown_garden');
    expect(gone.asked).toHaveLength(1);
  });

  it('knows what to show for each state', () => {
    const s = (over: Partial<Subscription>): Subscription => ({ ...ACTIVE, ...over });
    expect(view(NONE)).toBe('offer');
    expect(view(s({}))).toBe('running');
    expect(view(s({ renews: false }))).toBe('ending');
    expect(view(s({ state: 'lapsed' }))).toBe('late');
    expect(view(s({ state: 'lapsed', renews: false }))).toBe('offer');
    expect(view(s({ provider: 'google' }))).toBe('elsewhere');
    expect(view(s({ provider: 'apple', state: 'lapsed', renews: false }))).toBe('offer');
    expect(view(s({ provider: 'gift', renews: false }))).toBe('gift');
    expect(view(s({ provider: 'gift', state: 'lapsed', renews: false }))).toBe('offer');
  });

  it('does not guess when the answer has no known state', () => {
    expect(() => subscription({ state: 'maybe' })).toThrow(PayError);
    expect(() => subscription(null)).toThrow(PayError);
  });

  it('writes the price without empty cents', () => {
    expect(money({ amount: 200, currency: 'eur' }, 'nl').replace(/\s/g, ' ')).toBe('€ 2');
    expect(money({ amount: 250, currency: 'eur' }, 'nl').replace(/\s/g, ' ')).toBe('€ 2,50');
    expect(money({ amount: 200, currency: 'eur' }, 'en')).toBe('€2');
  });
});
