// Connecting with a QR code on the new device (shared/sync/SPEC.md §10): it shows a public key, and a device that syncs seals
// the plant code for it.
import { xchacha20poly1305 } from '@noble/ciphers/chacha.js';
import { x25519 } from '@noble/curves/ed25519.js';
import { blake2b } from '@noble/hashes/blake2.js';
import { sha256 } from '@noble/hashes/sha2.js';
import { bytesToHex, concatBytes, utf8ToBytes } from '@noble/hashes/utils.js';
import { fromBase64, toBase64 } from '../userdb/base64.ts';
import { SyncApi } from './api.ts';
import { PLANTS } from './code.ts';

const LABEL = utf8ToBytes('rjp-pair-v1');
const FORMAT = 1;
const SIZE = 1 + 32 + 24 + 14 + 16;
const LINK = 'https://redjeplant.nl/sync#';
const PREFIX = 'pair.';

export interface Pair {
  secret: Uint8Array;
  public: Uint8Array;
}

export function newPair(): Pair {
  const secret = x25519.utils.randomSecretKey();
  return { secret, public: x25519.getPublicKey(secret) };
}

export const pairLink = (key: Uint8Array): string => LINK + PREFIX + toBase64(key).replaceAll('+', '-').replaceAll('/', '_').replaceAll('=', '');

/** The key in a link, or in what follows its `#`; undefined when it is another link. */
export function readPairLink(text: string): Uint8Array | undefined {
  const key = /(?:^|#)pair\.([A-Za-z0-9_-]{43})$/.exec(text.trim())?.[1];
  return key === undefined ? undefined : fromBase64(key.replaceAll('-', '+').replaceAll('_', '/') + '=');
}

/** What the server calls it. */
export const pairId = (key: Uint8Array): Uint8Array => blake2b(concatBytes(LABEL, key), { dkLen: 16 });

/** Two plants that both screens show. */
export function pairNames(key: Uint8Array): [string, string] {
  const [a, b, c] = sha256(key) as unknown as [number, number, number];
  return [PLANTS[(a << 2) | (b >> 6)]!, PLANTS[((b & 63) << 4) | (c >> 4)]!];
}

/** x25519 of noble refuses a shared secret of only zeros. */
const boxKey = (secret: Uint8Array, other: Uint8Array, once: Uint8Array, key: Uint8Array): Uint8Array =>
  blake2b(concatBytes(LABEL, once, key), { key: x25519.getSharedSecret(secret, other), dkLen: 32 });

export function sealCode(key: Uint8Array, entropy: Uint8Array, secret = x25519.utils.randomSecretKey(), nonce = crypto.getRandomValues(new Uint8Array(24))): Uint8Array {
  const once = x25519.getPublicKey(secret);
  const box = xchacha20poly1305(boxKey(secret, key, once, key), nonce, concatBytes(LABEL, pairId(key))).encrypt(entropy);
  return concatBytes(Uint8Array.of(FORMAT), once, nonce, box);
}

export function openCode(pair: Pair, data: Uint8Array): Uint8Array {
  if (data.length !== SIZE || data[0] !== FORMAT) throw new Error('Unknown format');
  const once = data.slice(1, 33);
  return xchacha20poly1305(boxKey(pair.secret, once, once, pair.public), data.slice(33, 57), concatBytes(LABEL, pairId(pair.public))).decrypt(data.slice(57));
}

/** Asks while the page is in view, first often. Gives the code, or undefined when it took too long or was stopped. */
export async function waitForCode(pair: Pair, signal: AbortSignal, api = new SyncApi(undefined), minutes = 15): Promise<Uint8Array | undefined> {
  const id = bytesToHex(pairId(pair.public));
  const started = Date.now();
  while (Date.now() - started < minutes * 60_000) {
    await new Promise((resolve) => setTimeout(resolve, Date.now() - started < 120_000 ? 2000 : 5000));
    if (signal.aborted) return undefined;
    if (typeof document !== 'undefined' && document.visibilityState !== 'visible') continue;
    // Without a connection, or while the server is busy: the next time.
    const data = await api.pairing(id).then((p) => p.data, () => null);
    if (signal.aborted) return undefined;
    if (data) return openCode(pair, fromBase64(data));
  }
  return undefined;
}
