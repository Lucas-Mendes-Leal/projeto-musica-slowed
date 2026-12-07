declare module 'node:zlib' {
  export function inflateRawSync(buf: Uint8Array): Uint8Array;
}

declare module 'node:crypto' {
  export interface KeyObjectLike {
    readonly type: string;
  }

  export interface Verifier {
    update(data: Uint8Array): this;
    verify(key: KeyObjectLike, signature: Uint8Array): boolean;
  }

  export function generateKeyPairSync(
    type: 'rsa',
    options: {
      modulusLength: number;
      publicKeyEncoding: { type: string; format: string };
      privateKeyEncoding: { type: string; format: string };
    },
  ): { publicKey: string; privateKey: string };

  export function createPublicKey(input: {
    key: Uint8Array;
    format: string;
    type: string;
  }): KeyObjectLike;

  export function createVerify(algorithm: string): Verifier;
}
