// The keys of a garden, and what is encrypted with them (shared/sync/SPEC.md §2 and §3). The same bytes as libsodium.
import { xchacha20poly1305 } from '@noble/ciphers/chacha.js';
import { argon2idAsync } from '@noble/hashes/argon2.js';
import { blake2b } from '@noble/hashes/blake2.js';
import { bytesToHex, concatBytes, hexToBytes, utf8ToBytes } from '@noble/hashes/utils.js';

const FORMAT = 1;
const NONCE = 24;
const BLOCK = 256;

/** Everything a device needs, from the code. Takes a second or so: Argon2id with 64 MiB. */
export const deriveRoot = (entropy: Uint8Array): Promise<Uint8Array> =>
  argon2idAsync(entropy, utf8ToBytes('redjeplant-sync1'), { t: 3, m: 64 * 1024, p: 1, dkLen: 32 });

/** libsodium's crypto_kdf_derive_from_key. */
function subkey(root: Uint8Array, id: number, length: number): Uint8Array {
  const salt = new Uint8Array(16);
  salt[0] = id;
  const personalization = new Uint8Array(16);
  personalization.set(utf8ToBytes('rjp_sync'));
  return blake2b(new Uint8Array(0), { key: root, dkLen: length, salt, personalization });
}

const versionBytes = (version: number): Uint8Array => {
  const bytes = new Uint8Array(4);
  new DataView(bytes.buffer).setUint32(0, version);
  return bytes;
};

const randomNonce = (): Uint8Array => crypto.getRandomValues(new Uint8Array(NONCE));

export class GardenKeys {
  /** For the garden as such, as in `take-over`. A device adds its own id: `tokenOf`. */
  readonly token: string;
  readonly #recordKey: Uint8Array;
  readonly #nameKey: Uint8Array;
  readonly #photoKey: Uint8Array;

  constructor(root: Uint8Array) {
    this.token = `rjp1.${bytesToHex(subkey(root, 1, 16))}.${bytesToHex(subkey(root, 2, 32))}`;
    this.#recordKey = subkey(root, 3, 32);
    this.#nameKey = subkey(root, 4, 32);
    this.#photoKey = subkey(root, 5, 32);
  }

  /** For the Authorization header of a device. */
  tokenOf = (device: string): string => `${this.token}.${device}`;

  /** What the server calls a record. */
  recordName(id: string): Uint8Array {
    return blake2b(utf8ToBytes(id), { key: this.#nameKey, dkLen: 16 });
  }

  photoName(id: string): Uint8Array {
    return this.recordName(`photo:${id}`);
  }

  sealRecord(name: Uint8Array, version: number, json: string, nonce = randomNonce()): Uint8Array {
    return seal(this.#recordKey, recordData(name, version), padded(json), nonce);
  }

  openRecord(name: Uint8Array, version: number, data: Uint8Array): string {
    return text(open(this.#recordKey, recordData(name, version), data));
  }

  /** What a device tells the others about itself. */
  sealDevice(id: string, json: string, nonce = randomNonce()): Uint8Array {
    return seal(this.#recordKey, deviceData(id), padded(json), nonce);
  }

  openDevice(id: string, data: Uint8Array): string {
    return text(open(this.#recordKey, deviceData(id), data));
  }

  sealPhoto(name: Uint8Array, jpeg: Uint8Array, nonce = randomNonce()): Uint8Array {
    return seal(this.#photoKey, photoData(name), jpeg, nonce);
  }

  openPhoto(name: Uint8Array, data: Uint8Array): Uint8Array {
    return open(this.#photoKey, photoData(name), data);
  }
}

const recordData = (name: Uint8Array, version: number) => concatBytes(utf8ToBytes('rjp-rec-v1'), name, versionBytes(version));
const deviceData = (id: string) => concatBytes(utf8ToBytes('rjp-dev-v1'), hexToBytes(id));
const photoData = (name: Uint8Array) => concatBytes(utf8ToBytes('rjp-pic-v1'), name);

/** With spaces up to the next multiple of 256 bytes. */
function padded(json: string): Uint8Array {
  const bytes = utf8ToBytes(json);
  const full = new Uint8Array(Math.ceil(bytes.length / BLOCK) * BLOCK).fill(0x20);
  full.set(bytes);
  return full;
}

const text = (bytes: Uint8Array): string => new TextDecoder('utf-8', { fatal: true }).decode(bytes).trimEnd();

function seal(key: Uint8Array, data: Uint8Array, plain: Uint8Array, nonce: Uint8Array): Uint8Array {
  return concatBytes(Uint8Array.of(FORMAT), nonce, xchacha20poly1305(key, nonce, data).encrypt(plain));
}

function open(key: Uint8Array, data: Uint8Array, sealed: Uint8Array): Uint8Array {
  if (sealed[0] !== FORMAT) throw new Error('Unknown format');
  return xchacha20poly1305(key, sealed.subarray(1, 1 + NONCE), data).decrypt(sealed.subarray(1 + NONCE));
}
