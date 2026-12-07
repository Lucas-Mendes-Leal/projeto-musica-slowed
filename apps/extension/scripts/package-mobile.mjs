import crypto from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  collectDistEntries,
  createCrx3Buffer,
  createZipBuffer,
  transformManifestForFirefox,
} from './mobilePackager.mjs';

const scriptDir = dirname(fileURLToPath(import.meta.url));
const extensionDir = resolve(scriptDir, '..');
const repoRoot = resolve(extensionDir, '../..');
const distDir = resolve(extensionDir, 'dist');
const releaseDir = resolve(extensionDir, 'release');
const keyFilePath = resolve(repoRoot, 'data/keys/extension-dev.pem');

const manifestPath = resolve(distDir, 'manifest.json');
if (!existsSync(manifestPath)) {
  console.error(
    'Erro: apps/extension/dist/manifest.json nao encontrado. Rode "npm run build" primeiro.',
  );
  process.exit(1);
}

function loadOrCreatePrivateKey() {
  if (existsSync(keyFilePath)) {
    return readFileSync(keyFilePath, 'utf8');
  }

  mkdirSync(dirname(keyFilePath), { recursive: true });
  const { privateKey } = crypto.generateKeyPairSync('rsa', {
    modulusLength: 2048,
    publicKeyEncoding: { type: 'spki', format: 'pem' },
    privateKeyEncoding: { type: 'pkcs8', format: 'pem' },
  });
  writeFileSync(keyFilePath, privateKey, { encoding: 'utf8', mode: 0o600 });
  return privateKey;
}

const privateKeyPem = loadOrCreatePrivateKey();
const distEntries = collectDistEntries(distDir);
const rawManifest = JSON.parse(readFileSync(manifestPath, 'utf8'));

mkdirSync(releaseDir, { recursive: true });

// 1. Pacote ZIP Chromium (Edge Canary / Quetta / carga manual)
const chromiumZipBuffer = createZipBuffer(distEntries);
const chromiumZipPath = resolve(releaseDir, 'slowcore-studio-chromium.zip');
writeFileSync(chromiumZipPath, chromiumZipBuffer);

// 2. Pacote CRX3 assinado localmente (Edge Canary / Quetta Android)
const { crxBuffer, extensionId } = createCrx3Buffer(
  chromiumZipBuffer,
  privateKeyPem,
);
const chromiumCrxPath = resolve(releaseDir, 'slowcore-studio-chromium.crx');
writeFileSync(chromiumCrxPath, crxBuffer);

// 3. Pacote XPI adaptado para Firefox Android / Nightly (Gecko MV3)
const firefoxManifest = transformManifestForFirefox(rawManifest);
const firefoxManifestBuf = Buffer.from(
  `${JSON.stringify(firefoxManifest, null, 2)}\n`,
  'utf8',
);
const firefoxEntries = distEntries.map((entry) =>
  entry.name === 'manifest.json'
    ? { name: 'manifest.json', data: firefoxManifestBuf }
    : entry,
);
const firefoxXpiBuffer = createZipBuffer(firefoxEntries);
const firefoxXpiPath = resolve(
  releaseDir,
  'slowcore-studio-firefox-android.xpi',
);
writeFileSync(firefoxXpiPath, firefoxXpiBuffer);

function formatKb(bytes) {
  return `${(bytes / 1024).toFixed(1)} kB`;
}

console.log('Pacotes mobile gerados em apps/extension/release/:');
console.log(
  `- slowcore-studio-chromium.zip (${formatKb(chromiumZipBuffer.length)})`,
);
console.log(
  `- slowcore-studio-chromium.crx (${formatKb(crxBuffer.length)}) [ID: ${extensionId}]`,
);
console.log(
  `- slowcore-studio-firefox-android.xpi (${formatKb(firefoxXpiBuffer.length)})`,
);
