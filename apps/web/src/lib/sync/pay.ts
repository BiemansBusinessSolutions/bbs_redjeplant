// Paying for sync through Stripe: the calls to /v1/billing/stripe/ (server/STRIPE.md). No Svelte, so it is testable in Node.

export type Provider = 'stripe' | 'google' | 'apple' | 'gift';

/** Whether a garden is paid for, as the server tells it (server/site/src/Subscriptions.php). */
export interface Subscription {
  state: 'active' | 'lapsed' | 'none';
  provider: Provider | null;
  /** Sync works until then. */
  until: string | null;
  /** It is paid again after that. */
  renews: boolean;
  /** The plants stay readable on the server until then. */
  kept_until: string | null;
}

export interface Price {
  /** In cents, VAT included. */
  amount: number;
  currency: string;
  /** Stripe's page to stop with only the e-mail address of the payment; undefined when it is not set up. */
  manageUrl: string | undefined;
}

export interface PayState {
  subscription: Subscription;
  /** Until then everything paid can be had back. */
  withdrawUntil: string | null;
}

/** `code` is the error code of the API, or `offline` when there was no usable answer. */
export class PayError extends Error {
  readonly code: string;
  constructor(code: string) {
    super(code);
    this.code = code;
  }
}

type Fetch = typeof fetch;
type Body = Record<string, unknown>;

export class Pay {
  readonly #fetch: Fetch;
  constructor(fetcher: Fetch = (...args) => fetch(...args)) {
    this.#fetch = fetcher;
  }

  async price(): Promise<Price> {
    const b = await this.#call('GET', 'price');
    if (typeof b.amount !== 'number' || !(b.amount > 0) || typeof b.currency !== 'string' || !/^[a-z]{3}$/i.test(b.currency)) throw new PayError('offline');
    return { amount: b.amount, currency: b.currency, manageUrl: isStripe(b.manage_url) ? b.manage_url : undefined };
  }

  /** The address of the payment page. */
  checkout(token: string, language: string): Promise<string> {
    return this.#page('checkout', token, language);
  }

  /** The address of the page to change the payment method, see invoices and stop. */
  portal(token: string, language: string): Promise<string> {
    return this.#page('portal', token, language);
  }

  async refresh(token: string): Promise<PayState> {
    const b = await this.#call('POST', 'refresh', token);
    return { subscription: subscription(b.subscription), withdrawUntil: typeof b.withdraw_until === 'string' ? b.withdraw_until : null };
  }

  async withdraw(token: string): Promise<{ at: string; subscription: Subscription }> {
    const b = await this.#call('POST', 'withdraw', token);
    if (typeof b.withdrawn_at !== 'string') throw new PayError('offline');
    return { at: b.withdrawn_at, subscription: subscription(b.subscription) };
  }

  /**
   * After paying: asks until the payment is in. Returns the last answer, which is not active when it took too long.
   * @param waits milliseconds before each next question
   */
  async settled(token: string, waits: readonly number[] = [2000, 3000, 5000, 10_000, 15_000, 20_000], signal?: AbortSignal): Promise<PayState> {
    for (let i = 0; ; i++) {
      const wait = waits[i];
      try {
        const state = await this.refresh(token);
        if (state.subscription.state === 'active' || wait === undefined || signal?.aborted) return state;
      } catch (e) {
        // A failure on the way may pass; the last one counts.
        if (wait === undefined || signal?.aborted || (e instanceof PayError && e.code === 'unknown_garden')) throw e;
      }
      await new Promise((resolve) => setTimeout(resolve, wait));
      signal?.throwIfAborted();
    }
  }

  async #page(action: 'checkout' | 'portal', token: string, language: string): Promise<string> {
    const { url } = await this.#call('POST', action, token, { language });
    if (!isStripe(url)) throw new PayError('offline');
    return url;
  }

  async #call(method: 'GET' | 'POST', action: string, token?: string, body: Body = {}): Promise<Body> {
    const headers: Record<string, string> = { Accept: 'application/json' };
    if (token !== undefined) headers.Authorization = `Bearer ${token}`;
    if (method === 'POST') headers['Content-Type'] = 'application/json';
    let res: Response;
    let answer: unknown;
    try {
      const ask = () => this.#fetch(`/v1/billing/stripe/${action}`, { method, headers, cache: 'no-store', ...(method === 'POST' && { body: JSON.stringify(body) }) });
      // A browser may send this over a connection that was closed while the page stood open, and then does not repeat a POST
      // by itself. Every call here is safe to repeat.
      res = await ask().catch(ask);
      answer = await res.json();
    } catch {
      throw new PayError('offline');
    }
    if (typeof answer !== 'object' || answer === null) throw new PayError('offline');
    const b = answer as Body;
    if (!res.ok) throw new PayError(typeof b.error === 'string' ? b.error : 'offline');
    return b;
  }
}

/** The app only sends people to pages of Stripe. */
export function isStripe(url: unknown): url is string {
  if (typeof url !== 'string' || !URL.canParse(url)) return false;
  const { protocol, hostname } = new URL(url);
  return protocol === 'https:' && hostname.endsWith('.stripe.com');
}

export function subscription(value: unknown): Subscription {
  const s = (typeof value === 'object' && value !== null ? value : {}) as Body;
  const { state, provider, until, renews, kept_until } = s;
  if (state !== 'active' && state !== 'lapsed' && state !== 'none') throw new PayError('offline');
  return {
    state,
    provider: provider === 'stripe' || provider === 'google' || provider === 'apple' || provider === 'gift' ? provider : null,
    until: typeof until === 'string' ? until : null,
    renews: renews === true,
    kept_until: typeof kept_until === 'string' ? kept_until : null
  };
}

/** What the subscribe part of the page shows. */
export type View = 'offer' | 'gift' | 'running' | 'ending' | 'late' | 'elsewhere';

export function view(s: Subscription): View {
  if (s.state === 'none') return 'offer';
  // A gift runs out by itself, and is only to pay for after that.
  if (s.provider === 'gift') return s.state === 'active' ? 'gift' : 'offer';
  if ((s.provider === 'google' || s.provider === 'apple') && (s.state === 'active' || s.renews)) return 'elsewhere';
  if (s.state === 'active') return s.renews ? 'running' : 'ending';
  return s.renews ? 'late' : 'offer';
}

/** `€ 2`, and `€ 2,50` when there are cents. */
export function money(price: Pick<Price, 'amount' | 'currency'>, language: string): string {
  return new Intl.NumberFormat(language, { style: 'currency', currency: price.currency, trailingZeroDisplay: 'stripIfInteger' }).format(price.amount / 100);
}
