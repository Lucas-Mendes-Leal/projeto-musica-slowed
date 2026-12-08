import crypto from 'node:crypto';
import { inflateRawSync } from 'node:zlib';
import { describe, expect, it } from 'vitest';
import {
  FIREFOX_GECKO_ID,
  createCrx3Buffer,
  createZipBuffer,
  parseCrx3Header,
  transformManifestForFirefox,
} from '../../scripts/mobilePackager.mjs';

const encoder = new TextEncoder();
const decoder = new TextDecoder();

function readUInt32LE(bytes: Uint8Array, offset: number): number {
  return new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength).getUint32(
    offset,
    true,
  );
}

function readUInt16LE(bytes: Uint8Array, offset: number): number {
  return new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength).getUint16(
    offset,
    true,
  );
}

function writeUInt32LE(value: number): Uint8Array {
  const bytes = new Uint8Array(4);
  new DataView(bytes.buffer).setUint32(0, value, true);
  return bytes;
}

function findLastEocdOffset(zipBytes: Uint8Array): number {
  for (let i = zipBytes.length - 4; i >= 0; i -= 1) {
    if (
      zipBytes[i] === 0x50 &&
      zipBytes[i + 1] === 0x4b &&
      zipBytes[i + 2] === 0x05 &&
      zipBytes[i + 3] === 0x06
    ) {
      return i;
    }
  }
  return -1;
}

function extractZipEntries(zipBytes: Uint8Array): Map<string, Uint8Array> {
  const result = new Map<string, Uint8Array>();
  let offset = 0;

  while (offset + 4 <= zipBytes.length) {
    const sig = readUInt32LE(zipBytes, offset);
    if (sig !== 0x04034b50) {
      break;
    }

    const method = readUInt16LE(zipBytes, offset + 8);
    const compressedSize = readUInt32LE(zipBytes, offset + 18);
    const nameLength = readUInt16LE(zipBytes, offset + 26);
    const extraLength = readUInt16LE(zipBytes, offset + 28);

    const nameStart = offset + 30;
    const name = decoder.decode(zipBytes.subarray(nameStart, nameStart + nameLength));
    const dataStart = nameStart + nameLength + extraLength;
    const rawData = zipBytes.subarray(dataStart, dataStart + compressedSize);

    const uncompressed =
      method === 8 ? inflateRawSync(rawData) : new Uint8Array(rawData);
    result.set(name, new Uint8Array(uncompressed));
    offset = dataStart + compressedSize;
  }

  return result;
}

describe('mobilePackager', () => {
  it('adapta manifest MV3 para Firefox Android sem mutar o original', () => {
    const chromiumManifest = {
      manifest_version: 3,
      name: 'SlowCore Studio',
      version: '0.1.0',
      permissions: ['storage', 'activeTab', 'scripting', 'tabCapture', 'offscreen'],
      optional_host_permissions: ['https://soundcloud.com/*', 'https://*.bandcamp.com/*'],
      background: {
        service_worker: 'service-worker-loader.js',
        type: 'module',
      },
      web_accessible_resources: [
        {
          matches: ['https://m.youtube.com/*'],
          resources: ['assets/chunk.js'],
          use_dynamic_url: false,
        },
      ],
    };

    const firefoxManifest = transformManifestForFirefox(chromiumManifest) as {
      permissions?: string[];
      optional_host_permissions?: string[];
      background: { service_worker?: string; scripts?: string[]; type?: string };
      browser_specific_settings: {
        gecko: { id: string; strict_min_version: string };
        gecko_android: { strict_min_version: string };
      };
      web_accessible_resources: Array<{
        matches: string[];
        resources: string[];
        use_dynamic_url?: boolean;
      }>;
    };

    // Original nao mutado
    expect(chromiumManifest.background.service_worker).toBe('service-worker-loader.js');
    expect(chromiumManifest.web_accessible_resources[0]?.use_dynamic_url).toBe(false);

    // Manifest Firefox Android adaptado
    expect(firefoxManifest.background.service_worker).toBeUndefined();
    expect(firefoxManifest.background.scripts).toEqual(['service-worker-loader.js']);
    expect(firefoxManifest.background.type).toBe('module');
    expect(firefoxManifest.browser_specific_settings.gecko.id).toBe(FIREFOX_GECKO_ID);
    expect(firefoxManifest.browser_specific_settings.gecko_android.strict_min_version).toBe(
      '121.0',
    );
    expect(firefoxManifest.web_accessible_resources[0]).not.toHaveProperty(
      'use_dynamic_url',
    );
    expect(firefoxManifest.permissions).toEqual(['storage', 'activeTab', 'scripting']);
    expect(firefoxManifest.optional_host_permissions).toEqual([
      'https://soundcloud.com/*',
      'https://*.bandcamp.com/*',
    ]);
  });

  it('gera ZIP PKZIP valido preservando bytes, subpastas normalizadas e arquivos vazios', () => {
    const binarySample = new Uint8Array([137, 80, 78, 71, 13, 10, 26, 10, 1, 2, 3, 4]);
    const textSample = encoder.encode('SlowCore Studio Mobile Preset JSON\n'.repeat(12));
    const emptySample = new Uint8Array(0);

    const zip = createZipBuffer([
      { name: 'icons\\icon-16.png', data: binarySample },
      { name: '/manifest.json', data: textSample },
      { name: 'empty.txt', data: emptySample },
    ]);

    expect(readUInt32LE(zip, 0)).toBe(0x04034b50);
    const eocdOffset = findLastEocdOffset(zip);
    expect(eocdOffset).toBeGreaterThan(0);
    expect(readUInt16LE(zip, eocdOffset + 8)).toBe(3);

    const extracted = extractZipEntries(zip);
    expect(Array.from(extracted.keys())).toEqual([
      'empty.txt',
      'icons/icon-16.png',
      'manifest.json',
    ]);
    expect(extracted.get('icons/icon-16.png')).toEqual(binarySample);
    expect(extracted.get('manifest.json')).toEqual(textSample);
    expect(extracted.get('empty.txt')).toEqual(emptySample);
  });

  it('empacota CRX3 valido com cabecalho protobuf, Extension ID e assinatura RSA-SHA256 verificavel', () => {
    const { privateKey } = crypto.generateKeyPairSync('rsa', {
      modulusLength: 2048,
      publicKeyEncoding: { type: 'spki', format: 'pem' },
      privateKeyEncoding: { type: 'pkcs8', format: 'pem' },
    });

    const zip = createZipBuffer([
      { name: 'manifest.json', data: encoder.encode('{"manifest_version":3,"name":"Test"}') },
    ]);

    const { crxBuffer, extensionId, crxIdHex } = createCrx3Buffer(zip, privateKey);
    expect(extensionId).toMatch(/^[a-p]{32}$/);
    expect(crxIdHex).toHaveLength(32);

    const parsed = parseCrx3Header(crxBuffer);
    expect(parsed.magic).toBe('Cr24');
    expect(parsed.version).toBe(3);
    expect(parsed.extensionId).toBe(extensionId);
    expect(parsed.sha256WithRsaProofs).toHaveLength(1);
    expect(new Uint8Array(parsed.zipBuffer)).toEqual(new Uint8Array(zip));

    const proof = parsed.sha256WithRsaProofs[0]!;
    const pubKey = crypto.createPublicKey({
      key: proof.publicKey,
      format: 'der',
      type: 'spki',
    });

    const signedPrefix = encoder.encode('CRX3 SignedData\x00');
    const signedLenBuf = writeUInt32LE(parsed.signedHeaderData.length);

    const verifier = crypto.createVerify('RSA-SHA256');
    verifier.update(signedPrefix);
    verifier.update(signedLenBuf);
    verifier.update(parsed.signedHeaderData);
    verifier.update(parsed.zipBuffer);
    expect(verifier.verify(pubKey, proof.signature)).toBe(true);

    // Adulterar 1 byte invalida a assinatura CRX3
    const tamperedZip = new Uint8Array(parsed.zipBuffer);
    tamperedZip[0] = (tamperedZip[0] ?? 0) ^ 0xff;
    const badVerifier = crypto.createVerify('RSA-SHA256');
    badVerifier.update(signedPrefix);
    badVerifier.update(signedLenBuf);
    badVerifier.update(parsed.signedHeaderData);
    badVerifier.update(tamperedZip);
    expect(badVerifier.verify(pubKey, proof.signature)).toBe(false);
  });
});
