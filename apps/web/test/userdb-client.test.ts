import { describe, expect, it, vi } from 'vitest';
import { UserDbClient } from '../src/lib/userdb/client.ts';

/** Just enough of a Worker for the client: the test drives its events by hand. */
class FakeWorker {
  onmessage: ((ev: MessageEvent) => void) | null = null;
  onerror: ((ev: ErrorEvent) => void) | null = null;
  onmessageerror: ((ev: MessageEvent) => void) | null = null;
  posted: unknown[] = [];
  terminated = false;
  postMessage(msg: unknown): void {
    this.posted.push(msg);
  }
  terminate(): void {
    this.terminated = true;
  }
  ready(): void {
    this.onmessage?.({ data: { ready: true } } as MessageEvent);
  }
  reply(data: unknown): void {
    this.onmessage?.({ data } as MessageEvent);
  }
}

async function started(onFail = vi.fn()) {
  const fake = new FakeWorker();
  const starting = UserDbClient.start({ createWorker: () => fake as unknown as Worker, onFail });
  fake.ready();
  return { fake, client: await starting, onFail };
}

describe('UserDbClient', () => {
  it('settles a call with the worker reply', async () => {
    const { fake, client } = await started();
    const call = client.call('listPlants');
    fake.reply({ id: 1, ok: true, value: [] });
    await expect(call).resolves.toEqual([]);
  });

  it('rejects a pending call when the worker dies, and later calls at once', async () => {
    const { fake, client, onFail } = await started();
    const pending = client.call('listPlants');
    fake.onerror?.({ message: 'boom' } as ErrorEvent);
    await expect(pending).rejects.toThrow(/boom/);
    expect(onFail).toHaveBeenCalledOnce();
    const before = fake.posted.length;
    await expect(client.call('listPlants')).rejects.toThrow();
    expect(fake.posted.length).toBe(before);
  });

  it('treats an unreadable reply as a dead worker', async () => {
    const { fake, client, onFail } = await started();
    const pending = client.call('getPlant', 'x');
    fake.onmessageerror?.({ data: null } as MessageEvent);
    await expect(pending).rejects.toThrow();
    expect(onFail).toHaveBeenCalledOnce();
  });

  it('rejects start when the worker fails before it is ready', async () => {
    const fake = new FakeWorker();
    const starting = UserDbClient.start({ createWorker: () => fake as unknown as Worker });
    fake.onerror?.({ message: 'no wasm' } as ErrorEvent);
    await expect(starting).rejects.toThrow(/no wasm/);
  });
});
