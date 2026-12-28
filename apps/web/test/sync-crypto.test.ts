import { bytesToHex, hexToBytes } from '@noble/hashes/utils.js';
import { describe, expect, it } from 'vitest';
import shared from '../../../shared/conformance/sync/crypto.json' with { type: 'json' };
import { codeLink, codeNames, findPlant, newEntropy, readCode, suggestPlants } from '../src/lib/sync/code.ts';
import { deriveRoot, GardenKeys } from '../src/lib/sync/crypto.ts';
import { newPair, openCode, pairId, pairLink, pairNames, readPairLink, sealCode } from '../src/lib/sync/pair.ts';
import { fromBase64, toBase64 } from '../src/lib/userdb/base64.ts';

describe('the plant code', () => {
  it('is written and read like the shared vectors', () => {
    for (const v of shared.vectors) {
      const entropy = hexToBytes(v.entropy);
      expect(codeNames(entropy).join(' ')).toBe(v.code);
      expect(codeLink(entropy)).toBe(v.link);
      expect(readCode(v.code)).toEqual({ ok: true, entropy });
    }
  });

  it('is read however it was written down', () => {
    for (const text of shared.reading.accepted) expect(readCode(text), text).toEqual({ ok: true, entropy: hexToBytes(shared.vectors[0]!.entropy) });
  });

  it('says what is wrong with it', () => {
    for (const { text, ...problem } of shared.reading.refused) expect(readCode(text), text).toMatchObject({ ok: false, ...problem });
  });

  it('is another one every time', () => {
    const codes = Array.from({ length: 50 }, () => codeNames(newEntropy()).join(' '));
    expect(new Set(codes).size).toBe(50);
    expect(codes.every((c) => readCode(c).ok)).toBe(true);
  });

  it('finishes a name', () => {
    expect(suggestPlants('mon')).toContain('Monstera');
    expect(suggestPlants(' ')).toEqual([]);
    expect(findPlant('mons')).toBe('Monstera');
    expect(findPlant('mon')).toBeUndefined();
  });
});

describe('the keys of a garden', () => {
  it('are those of libsodium', async () => {
    for (const v of shared.vectors) {
      expect(bytesToHex(await deriveRoot(hexToBytes(v.entropy)))).toBe(v.root);
      expect(new GardenKeys(hexToBytes(v.root)).token).toBe(`rjp1.${v.garden_id}.${v.secret}`);
    }
  }, 60_000);

  it('encrypt and decrypt like libsodium', () => {
    for (const v of shared.vectors) {
      const keys = new GardenKeys(hexToBytes(v.root));
      for (const r of v.records) {
        const name = keys.recordName(r.id);
        expect(bytesToHex(name)).toBe(r.name);
        expect(toBase64(keys.sealRecord(name, r.version, r.json, hexToBytes(r.nonce)))).toBe(r.data);
        expect(keys.openRecord(name, r.version, fromBase64(r.data))).toBe(r.json);
      }
      expect(keys.tokenOf(v.device.id)).toBe(v.device.token);
      expect(toBase64(keys.sealDevice(v.device.id, v.device.json, hexToBytes(v.device.nonce)))).toBe(v.device.data);
      expect(keys.openDevice(v.device.id, fromBase64(v.device.data))).toBe(v.device.json);
      const name = keys.photoName(v.photo.id);
      expect(bytesToHex(name)).toBe(v.photo.name);
      expect(toBase64(keys.sealPhoto(name, fromBase64(v.photo.jpeg), hexToBytes(v.photo.nonce)))).toBe(v.photo.data);
      expect(toBase64(keys.openPhoto(name, fromBase64(v.photo.data)))).toBe(v.photo.jpeg);
    }
  });

  it('refuse a record in another place, of another version, or changed', () => {
    const v = shared.vectors[0]!;
    const keys = new GardenKeys(hexToBytes(v.root));
    const [r, other] = [v.records[0]!, v.records[1]!];
    const data = fromBase64(r.data);
    expect(() => keys.openRecord(keys.recordName(other.id), r.version, data)).toThrow();
    expect(() => keys.openRecord(keys.recordName(r.id), r.version + 1, data)).toThrow();
    for (const at of [0, 1, 30, data.length - 1]) {
      const changed = data.slice();
      changed[at]! ^= 1;
      expect(() => keys.openRecord(keys.recordName(r.id), r.version, changed)).toThrow();
    }
  });
});

describe('connecting with a QR code on the new device', () => {
  it('gives the bytes of libsodium', () => {
    for (const v of shared.pairing) {
      const pair = { secret: hexToBytes(v.private_key), public: hexToBytes(v.public_key) };
      expect(pairLink(pair.public)).toBe(v.link);
      expect(readPairLink(v.link)).toEqual(pair.public);
      expect(readPairLink(v.link.split('#')[1]!)).toEqual(pair.public);
      expect(bytesToHex(pairId(pair.public))).toBe(v.pair_id);
      expect(pairNames(pair.public)).toEqual(v.names);
      expect(toBase64(sealCode(pair.public, hexToBytes(v.entropy), hexToBytes(v.sender_private_key), hexToBytes(v.nonce)))).toBe(v.data);
      expect(bytesToHex(openCode(pair, fromBase64(v.data)))).toBe(v.entropy);
    }
  });

  it('is only for the device that showed it, and unchanged', () => {
    const pair = newPair();
    const data = sealCode(pair.public, new Uint8Array(14).fill(5));
    expect(openCode(pair, data)).toEqual(new Uint8Array(14).fill(5));
    expect(() => openCode(newPair(), data)).toThrow();
    for (const at of [0, 1, 40, data.length - 1]) {
      const changed = data.slice();
      changed[at]! ^= 1;
      expect(() => openCode(pair, changed)).toThrow();
    }
    expect(() => openCode(pair, data.slice(0, 60))).toThrow();
  });

  it('refuses a public key that gives no secret', () => {
    expect(() => sealCode(new Uint8Array(32), new Uint8Array(14))).toThrow();
  });

  it('knows its link from a plant code', () => {
    expect(readPairLink(shared.vectors[0]!.link)).toBeUndefined();
    expect(readPairLink('pair.abc')).toBeUndefined();
    expect(readCode(shared.pairing[0]!.link).ok).toBe(false);
  });
});
