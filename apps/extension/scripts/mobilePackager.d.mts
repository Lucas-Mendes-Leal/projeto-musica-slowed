export const FIREFOX_GECKO_ID: string;

export interface ZipEntryInput {
  readonly name: string;
  readonly data: Uint8Array;
}

export interface Crx3BuildResult {
  readonly crxBuffer: Uint8Array;
  readonly extensionId: string;
  readonly crxIdHex: string;
}

export interface Crx3ParsedHeader {
  readonly magic: string;
  readonly version: number;
  readonly headerSize: number;
  readonly sha256WithRsaProofs: ReadonlyArray<{
    readonly publicKey: Uint8Array;
    readonly signature: Uint8Array;
  }>;
  readonly signedHeaderData: Uint8Array;
  readonly crxId: Uint8Array;
  readonly extensionId: string;
  readonly zipBuffer: Uint8Array;
}

export function crc32(buffer: Uint8Array): number;
export function crxIdToExtensionId(crxId: Uint8Array): string;
export function normalizeZipEntryName(name: string): string;
export function createZipBuffer(entries: readonly ZipEntryInput[]): Uint8Array;
export function createCrx3Buffer(
  zipBuffer: Uint8Array,
  privateKeyPem: string,
): Crx3BuildResult;
export function parseCrx3Header(crxBuffer: Uint8Array): Crx3ParsedHeader;
export function transformManifestForFirefox<T extends Record<string, unknown>>(
  manifest: T,
  geckoId?: string,
): Record<string, unknown>;
export function collectDistEntries(
  distDir: string,
  rootDir?: string,
): Array<{ name: string; data: Uint8Array }>;
