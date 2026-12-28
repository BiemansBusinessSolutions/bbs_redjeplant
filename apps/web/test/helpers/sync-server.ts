// The sync API in memory, with the rules of server/site/src (shared/sync/SPEC.md §4), as a `fetch`.
import type { SubscriptionState } from '../../src/lib/sync/api.ts';

interface Garden { secret: string; epoch: string; ref: string; seq: number; state: SubscriptionState; renews: boolean; records: Map<string, { seq: number; version: number; data: string }>; photos: Map<string, Uint8Array>; devices: Map<string, string | null> }

export class FakeServer {
  readonly gardens = new Map<string, Garden>();
  /** Codes that wait for a new device. */
  readonly pairs = new Map<string, string>();
  offline = false;
  /** Every request, as `METHOD path`. */
  readonly log: string[] = [];
  /** Called before a request is handled, to let something happen in between. */
  before: ((request: string) => void | Promise<void>) | undefined;
  /** Drops the answer to the next request of this kind, after handling it. */
  dropAnswerTo: string | undefined;

  of(token: string): Garden {
    // Undefined when it was deleted; the tests look at that too.
    return this.gardens.get(token.split('.')[1]!)!;
  }

  fetch = async (input: RequestInfo | URL, init: RequestInit = {}): Promise<Response> => {
    const url = new URL(String(input), 'https://test');
    const request = `${init.method} ${url.pathname.replace('/v1/sync/', '')}`;
    if (this.offline) throw new TypeError('offline');
    this.log.push(request);
    await this.before?.(request);
    const [status, body] = await this.#handle(request, url, new Headers(init.headers).get('Authorization') ?? '', init.body);
    if (this.dropAnswerTo === request) {
      this.dropAnswerTo = undefined;
      throw new TypeError('connection lost');
    }
    return body instanceof Uint8Array ? new Response(body as Uint8Array<ArrayBuffer>, { status }) : Response.json(body, { status });
  };

  #info(g: Garden) {
    return {
      epoch: g.epoch, billing_ref: g.ref, seq: g.seq, records: g.records.size, photo_bytes: 0, photo_bytes_max: 1,
      subscription: { state: g.state, provider: null, until: null, renews: g.renews, kept_until: null },
      devices: [...g.devices].flatMap(([id, data]) => (data === null ? [] : [{ id, data }]))
    };
  }

  async #handle(request: string, url: URL, auth: string, raw: unknown): Promise<[number, unknown]> {
    const pair = /^(GET|PUT) pair\/([0-9a-f]{32})$/.exec(request);
    if (pair?.[1] === 'GET') return [200, { data: this.pairs.get(pair[2]!) ?? null }];
    const [, id, secret, device] = auth.split('.') as [string, string, string, string?];
    let g = this.gardens.get(id);
    if (request === 'PUT garden' && !g) {
      g = { secret, epoch: crypto.randomUUID(), ref: crypto.randomUUID(), seq: 0, state: 'none', renews: false, records: new Map(), photos: new Map(), devices: new Map() };
      this.gardens.set(id, g);
    }
    if (!g || g.secret !== secret) return [401, { error: 'unknown_garden' }];
    if (device && g.devices.get(device) === null) return [401, { error: 'device_removed' }];
    const body = typeof raw === 'string' ? (JSON.parse(raw) as Record<string, unknown>) : {};
    if (request === 'PUT garden' || request === 'GET garden') return [200, this.#info(g)];
    if (pair) return this.pairs.has(pair[2]!) ? [409, { error: 'answered' }] : (this.pairs.set(pair[2]!, body.data as string), [200, {}]);
    if (request === 'PUT device') return (g.devices.set(device!, body.data as string), [200, {}]);
    if (request.startsWith('DELETE devices/')) {
      const other = request.slice('DELETE devices/'.length);
      if (other === device) g.devices.delete(other);
      else if (g.devices.has(other)) g.devices.set(other, null);
      return [200, {}];
    }
    if (request === 'DELETE garden') return g.renews ? [409, { error: 'subscription_renews' }] : (this.gardens.delete(id), [200, {}]);
    if (request === 'POST garden/take-over') {
      const old = this.of(body.from as string) as Garden | undefined;
      if (!old) return [401, { error: 'unknown_garden' }];
      if (old.state !== 'none') [g.state, g.renews, g.ref, old.state, old.renews, old.ref] = [old.state, old.renews, old.ref, 'none', false, crypto.randomUUID()];
      return [200, this.#info(g)];
    }
    if (request === 'GET records') {
      const since = Number(url.searchParams.get('since'));
      if (url.searchParams.get('epoch') !== g.epoch || since > g.seq) return [409, { error: 'start_over' }];
      const all = [...g.records].filter(([, r]) => r.seq > since).sort((a, b) => a[1].seq - b[1].seq);
      const page = all.slice(0, 7);
      const more = all.length > page.length;
      return [200, { epoch: g.epoch, next: more ? page.at(-1)![1].seq : g.seq, more, records: page.map(([name, r]) => ({ id: name, version: r.version, data: r.data })) }];
    }
    const write = !request.startsWith('GET') && !request.startsWith('DELETE');
    if (write && g.state !== 'active') return [402, { error: 'subscription_required' }];
    if (request === 'POST records') {
      if (body.epoch !== g.epoch) return [409, { error: 'start_over' }];
      return [200, { epoch: g.epoch, results: (body.records as { id: string; base: number; data: string }[]).map((r) => {
        const version = g.records.get(r.id)?.version ?? 0;
        if (version !== r.base) return { id: r.id, ok: false, version };
        g.records.set(r.id, { seq: ++g.seq, version: version + 1, data: r.data });
        return { id: r.id, ok: true, version: version + 1 };
      }) }];
    }
    const photo = /photos\/([0-9a-f]{32})$/.exec(request)?.[1];
    if (!photo) return [405, { error: 'method_not_allowed' }];
    if (request.startsWith('PUT')) g.photos.set(photo, new Uint8Array(raw as Uint8Array));
    if (request.startsWith('DELETE')) g.photos.delete(photo);
    if (!request.startsWith('GET')) return [200, {}];
    return g.photos.has(photo) ? [200, g.photos.get(photo)] : [404, { error: 'no_photo' }];
  }
}
