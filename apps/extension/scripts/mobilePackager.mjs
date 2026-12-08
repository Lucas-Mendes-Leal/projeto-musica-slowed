import crypto from 'node:crypto';
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join, relative } from 'node:path';
import { deflateRawSync } from 'node:zlib';

export const FIREFOX_GECKO_ID = '{7c8b4e3a-2b5c-4f8a-9e1d-5b2c6a9f0101}';

const CRX3_MAGIC = Buffer.from('Cr24', 'ascii');
const CRX3_SIGNED_DATA_PREFIX = Buffer.from('CRX3 SignedData\x00', 'ascii');

const CRC_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let n = 0; n < 256; n += 1) {
    let c = n;
    for (let k = 0; k < 8; k += 1) {
      c = (c & 1) !== 0 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    }
    table[n] = c >>> 0;
  }
  return table;
})();

export function crc32(buffer) {
  let crc = 0xffffffff;
  for (let i = 0; i < buffer.length; i += 1) {
    crc = CRC_TABLE[(crc ^ buffer[i]) & 0xff] ^ (crc >>> 8);
  }
  return (crc ^ 0xffffffff) >>> 0;
}

function encodeVarint(value) {
  let num = BigInt(value);
  if (num < 0n) {
    throw new Error(`Varint negativo nao suportado: ${value}`);
  }
  const bytes = [];
  do {
    let byte = Number(num & 0x7fn);
    num >>= 7n;
    if (num > 0n) {
      byte |= 0x80;
    }
    bytes.push(byte);
  } while (num > 0n);
  return Buffer.from(bytes);
}

function decodeVarint(buffer, offset) {
  let result = 0n;
  let shift = 0n;
  let cursor = offset;

  while (cursor < buffer.length) {
    const byte = buffer[cursor];
    cursor += 1;
    result |= BigInt(byte & 0x7f) << shift;
    if ((byte & 0x80) === 0) {
      return { value: Number(result), nextOffset: cursor };
    }
    shift += 7n;
  }

  throw new Error('Varint truncado no cabecalho CRX3.');
}

function encodeLengthDelimitedField(fieldNumber, payload) {
  const tag = (BigInt(fieldNumber) << 3n) | 2n;
  return Buffer.concat([
    encodeVarint(tag),
    encodeVarint(payload.length),
    payload,
  ]);
}

function readLengthDelimitedFields(buffer) {
  const fields = [];
  let offset = 0;

  while (offset < buffer.length) {
    const tagDecoded = decodeVarint(buffer, offset);
    offset = tagDecoded.nextOffset;
    const fieldNumber = tagDecoded.value >>> 3;
    const wireType = tagDecoded.value & 0x07;

    if (wireType !== 2) {
      throw new Error(`Wire type protobuf nao suportado (${wireType}) no CRX3.`);
    }

    const lenDecoded = decodeVarint(buffer, offset);
    offset = lenDecoded.nextOffset;
    const end = offset + lenDecoded.value;
    if (end > buffer.length) {
      throw new Error('Campo protobuf excede o tamanho do cabecalho CRX3.');
    }

    fields.push({
      fieldNumber,
      payload: buffer.subarray(offset, end),
    });
    offset = end;
  }

  return fields;
}

export function crxIdToExtensionId(crxId) {
  let id = '';
  for (let i = 0; i < crxId.length; i += 1) {
    const b = crxId[i];
    id += String.fromCharCode(97 + ((b >>> 4) & 0x0f));
    id += String.fromCharCode(97 + (b & 0x0f));
  }
  return id;
}

export function normalizeZipEntryName(name) {
  return name.replace(/\\/g, '/').replace(/^\/+/, '');
}

export function createZipBuffer(entries) {
  const sorted = [...entries]
    .map((entry) => ({
      name: normalizeZipEntryName(entry.name),
      data: Buffer.isBuffer(entry.data) ? entry.data : Buffer.from(entry.data),
    }))
    .filter((entry) => entry.name.length > 0)
    .sort((a, b) => a.name.localeCompare(b.name));

  const localParts = [];
  const centralParts = [];
  let offset = 0;

  // Timestamp DOS fixo (2025-01-01 00:00:00) para build deterministico
  const dosTime = 0x0000;
  const dosDate = 0x5a21;
  const utf8Flag = 0x0800;

  for (const entry of sorted) {
    const nameBuf = Buffer.from(entry.name, 'utf8');
    const dataCrc = crc32(entry.data);
    const compressed =
      entry.data.length > 0 ? deflateRawSync(entry.data, { level: 9 }) : entry.data;
    const useDeflate = entry.data.length > 0 && compressed.length < entry.data.length;
    const method = useDeflate ? 8 : 0;
    const payload = useDeflate ? compressed : entry.data;

    const localHeader = Buffer.alloc(30);
    localHeader.writeUInt32LE(0x04034b50, 0);
    localHeader.writeUInt16LE(20, 4);
    localHeader.writeUInt16LE(utf8Flag, 6);
    localHeader.writeUInt16LE(method, 8);
    localHeader.writeUInt16LE(dosTime, 10);
    localHeader.writeUInt16LE(dosDate, 12);
    localHeader.writeUInt32LE(dataCrc, 14);
    localHeader.writeUInt32LE(payload.length, 18);
    localHeader.writeUInt32LE(entry.data.length, 22);
    localHeader.writeUInt16LE(nameBuf.length, 26);
    localHeader.writeUInt16LE(0, 28);

    const centralHeader = Buffer.alloc(46);
    centralHeader.writeUInt32LE(0x02014b50, 0);
    centralHeader.writeUInt16LE(20, 4);
    centralHeader.writeUInt16LE(20, 6);
    centralHeader.writeUInt16LE(utf8Flag, 8);
    centralHeader.writeUInt16LE(method, 10);
    centralHeader.writeUInt16LE(dosTime, 12);
    centralHeader.writeUInt16LE(dosDate, 14);
    centralHeader.writeUInt32LE(dataCrc, 16);
    centralHeader.writeUInt32LE(payload.length, 20);
    centralHeader.writeUInt32LE(entry.data.length, 24);
    centralHeader.writeUInt16LE(nameBuf.length, 28);
    centralHeader.writeUInt16LE(0, 30);
    centralHeader.writeUInt16LE(0, 32);
    centralHeader.writeUInt16LE(0, 34);
    centralHeader.writeUInt16LE(0, 36);
    centralHeader.writeUInt32LE(0, 38);
    centralHeader.writeUInt32LE(offset, 42);

    localParts.push(localHeader, nameBuf, payload);
    centralParts.push(centralHeader, nameBuf);

    offset += localHeader.length + nameBuf.length + payload.length;
  }

  const centralDir = Buffer.concat(centralParts);
  const endOfCentralDir = Buffer.alloc(22);
  endOfCentralDir.writeUInt32LE(0x06054b50, 0);
  endOfCentralDir.writeUInt16LE(0, 4);
  endOfCentralDir.writeUInt16LE(0, 6);
  endOfCentralDir.writeUInt16LE(sorted.length, 8);
  endOfCentralDir.writeUInt16LE(sorted.length, 10);
  endOfCentralDir.writeUInt32LE(centralDir.length, 12);
  endOfCentralDir.writeUInt32LE(offset, 16);
  endOfCentralDir.writeUInt16LE(0, 20);

  return Buffer.concat([...localParts, centralDir, endOfCentralDir]);
}

export function createCrx3Buffer(zipBuffer, privateKeyPem) {
  const publicKey = crypto.createPublicKey(privateKeyPem);
  const publicKeyDer = publicKey.export({ type: 'spki', format: 'der' });

  const crxId = crypto.createHash('sha256').update(publicKeyDer).digest().subarray(0, 16);
  const signedHeaderData = encodeLengthDelimitedField(1, crxId);

  const signedHeaderLen = Buffer.alloc(4);
  signedHeaderLen.writeUInt32LE(signedHeaderData.length, 0);

  const signer = crypto.createSign('RSA-SHA256');
  signer.update(CRX3_SIGNED_DATA_PREFIX);
  signer.update(signedHeaderLen);
  signer.update(signedHeaderData);
  signer.update(zipBuffer);
  const signature = signer.sign(privateKeyPem);

  const rsaProof = Buffer.concat([
    encodeLengthDelimitedField(1, publicKeyDer),
    encodeLengthDelimitedField(2, signature),
  ]);

  const crxHeader = Buffer.concat([
    encodeLengthDelimitedField(2, rsaProof),
    encodeLengthDelimitedField(10000, signedHeaderData),
  ]);

  const prefix = Buffer.alloc(12);
  CRX3_MAGIC.copy(prefix, 0);
  prefix.writeUInt32LE(3, 4);
  prefix.writeUInt32LE(crxHeader.length, 8);

  return {
    crxBuffer: Buffer.concat([prefix, crxHeader, zipBuffer]),
    extensionId: crxIdToExtensionId(crxId),
    crxIdHex: crxId.toString('hex'),
  };
}

export function parseCrx3Header(crxBuffer) {
  if (crxBuffer.length < 12) {
    throw new Error('Arquivo CRX3 muito curto.');
  }
  const magic = crxBuffer.subarray(0, 4).toString('ascii');
  if (magic !== 'Cr24') {
    throw new Error(`Magic invalido no CRX3: ${magic}`);
  }
  const version = crxBuffer.readUInt32LE(4);
  if (version !== 3) {
    throw new Error(`Versao CRX nao suportada: ${version}`);
  }
  const headerSize = crxBuffer.readUInt32LE(8);
  const headerEnd = 12 + headerSize;
  if (headerEnd > crxBuffer.length) {
    throw new Error('Cabecalho CRX3 excede tamanho do arquivo.');
  }

  const headerBytes = crxBuffer.subarray(12, headerEnd);
  const zipBuffer = crxBuffer.subarray(headerEnd);

  const sha256WithRsaProofs = [];
  let signedHeaderData = Buffer.alloc(0);

  for (const field of readLengthDelimitedFields(headerBytes)) {
    if (field.fieldNumber === 2) {
      let publicKey = Buffer.alloc(0);
      let signature = Buffer.alloc(0);
      for (const proofField of readLengthDelimitedFields(field.payload)) {
        if (proofField.fieldNumber === 1) {
          publicKey = proofField.payload;
        } else if (proofField.fieldNumber === 2) {
          signature = proofField.payload;
        }
      }
      sha256WithRsaProofs.push({ publicKey, signature });
    } else if (field.fieldNumber === 10000) {
      signedHeaderData = field.payload;
    }
  }

  let crxId = Buffer.alloc(0);
  for (const signedField of readLengthDelimitedFields(signedHeaderData)) {
    if (signedField.fieldNumber === 1) {
      crxId = signedField.payload;
    }
  }

  return {
    magic,
    version,
    headerSize,
    sha256WithRsaProofs,
    signedHeaderData,
    crxId,
    extensionId: crxIdToExtensionId(crxId),
    zipBuffer,
  };
}

export function transformManifestForFirefox(manifest, geckoId = FIREFOX_GECKO_ID) {
  const cloned = JSON.parse(JSON.stringify(manifest));

  if (Array.isArray(cloned.permissions)) {
    const chromiumOnly = new Set(['tabCapture', 'offscreen']);
    cloned.permissions = cloned.permissions.filter((perm) => !chromiumOnly.has(perm));
  }

  cloned.browser_specific_settings = {
    gecko: {
      id: geckoId,
      strict_min_version: '120.0',
    },
    gecko_android: {
      strict_min_version: '121.0',
    },
  };

  if (cloned.background && typeof cloned.background === 'object') {
    const sw = cloned.background.service_worker;
    delete cloned.background.service_worker;
    if (typeof sw === 'string' && sw.trim().length > 0) {
      cloned.background.scripts = [sw];
      if (!cloned.background.type) {
        cloned.background.type = 'module';
      }
    }
  }

  if (Array.isArray(cloned.web_accessible_resources)) {
    cloned.web_accessible_resources = cloned.web_accessible_resources.map((entry) => {
      if (!entry || typeof entry !== 'object') {
        return entry;
      }
      const { use_dynamic_url: _removed, ...rest } = entry;
      return rest;
    });
  }

  return cloned;
}

export function collectDistEntries(distDir, rootDir = distDir) {
  const items = readdirSync(distDir);
  const collected = [];

  for (const item of items) {
    const fullPath = join(distDir, item);
    const stats = statSync(fullPath);
    if (stats.isDirectory()) {
      collected.push(...collectDistEntries(fullPath, rootDir));
    } else if (stats.isFile()) {
      collected.push({
        name: normalizeZipEntryName(relative(rootDir, fullPath)),
        data: readFileSync(fullPath),
      });
    }
  }

  return collected;
}
