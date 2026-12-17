/**
 * Fase 17.2 — cores da capa para os fundos do Player.
 *
 * Cálculo próprio e leve (sem biblioteca): a capa é reduzida a ~48 px, as cores são agrupadas
 * em caixas de 4 bits por canal e saem três cores:
 * - `base`: a cor que mais aparece, escurecida para o texto branco continuar legível;
 * - `accent`: a cor mais viva com presença razoável na capa;
 * - `light`: um tom claro para brilhos.
 */

export interface CoverPalette {
  readonly base: string;
  readonly accent: string;
  readonly light: string;
}

/** Roxo do tema (docs/design.md), usado sem capa ou quando a capa não pode ser lida. */
export const DEFAULT_COVER_PALETTE: CoverPalette = {
  base: '#2e1065',
  accent: '#8b5cf6',
  light: '#c4b5fd',
};

export const COVER_SAMPLE_SIZE = 48;
const MIN_OPAQUE_PIXELS = 16;
const BASE_MAX_LIGHTNESS = 0.32;
const LIGHT_MIN_LIGHTNESS = 0.72;

interface Bin {
  count: number;
  r: number;
  g: number;
  b: number;
}

export interface Hsl {
  readonly h: number;
  readonly s: number;
  readonly l: number;
}

export function rgbToHsl(r: number, g: number, b: number): Hsl {
  const rn = r / 255;
  const gn = g / 255;
  const bn = b / 255;
  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const l = (max + min) / 2;
  if (max === min) return { h: 0, s: 0, l };
  const d = max - min;
  const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
  let h: number;
  if (max === rn) h = (gn - bn) / d + (gn < bn ? 6 : 0);
  else if (max === gn) h = (bn - rn) / d + 2;
  else h = (rn - gn) / d + 4;
  return { h: h * 60, s, l };
}

export function hslToHex({ h, s, l }: Hsl): string {
  const k = (n: number) => (n + h / 30) % 12;
  const a = s * Math.min(l, 1 - l);
  const f = (n: number) => l - a * Math.max(-1, Math.min(k(n) - 3, Math.min(9 - k(n), 1)));
  const hex = (v: number) => Math.round(Math.min(1, Math.max(0, v)) * 255).toString(16).padStart(2, '0');
  return `#${hex(f(0))}${hex(f(8))}${hex(f(4))}`;
}

/**
 * Extrai a paleta dos pixels RGBA da capa reduzida. Devolve `null` quando quase tudo é
 * transparente (imagem vazia).
 */
export function extractCoverPalette(rgba: ArrayLike<number>): CoverPalette | null {
  const bins = new Map<number, Bin>();
  let opaque = 0;
  for (let i = 0; i + 3 < rgba.length; i += 4) {
    if ((rgba[i + 3] ?? 0) < 128) continue;
    const r = rgba[i] ?? 0;
    const g = rgba[i + 1] ?? 0;
    const b = rgba[i + 2] ?? 0;
    const key = ((r >> 4) << 8) | ((g >> 4) << 4) | (b >> 4);
    const bin = bins.get(key);
    if (bin) {
      bin.count += 1;
      bin.r += r;
      bin.g += g;
      bin.b += b;
    } else {
      bins.set(key, { count: 1, r, g, b });
    }
    opaque += 1;
  }
  if (opaque < MIN_OPAQUE_PIXELS) return null;

  const colors = [...bins.values()].map((bin) => {
    const hsl = rgbToHsl(bin.r / bin.count, bin.g / bin.count, bin.b / bin.count);
    return { share: bin.count / opaque, hsl };
  });

  // base: a cor dominante, puxando para as que têm alguma cor (cinza puro vira um base neutro)
  const dominant = colors.reduce((best, c) =>
    c.share * (0.6 + c.hsl.s) > best.share * (0.6 + best.hsl.s) ? c : best,
  );
  const base: Hsl = {
    h: dominant.hsl.h,
    s: Math.min(0.75, dominant.hsl.s),
    l: Math.min(BASE_MAX_LIGHTNESS, Math.max(0.12, dominant.hsl.l * 0.6)),
  };

  // accent: a mais viva entre as que ocupam pelo menos 1,5% da capa
  const visible = colors.filter((c) => c.share >= 0.015);
  const pool = visible.length > 0 ? visible : colors;
  const vivid = pool.reduce((best, c) => {
    const score = (c: { share: number; hsl: Hsl }) =>
      Math.sqrt(c.share) * c.hsl.s * c.hsl.s * (1 - Math.abs(c.hsl.l - 0.55));
    return score(c) > score(best) ? c : best;
  });
  const grayCover = vivid.hsl.s < 0.12;
  const accent: Hsl = grayCover
    ? { h: 0, s: 0, l: 0.62 }
    : { h: vivid.hsl.h, s: Math.max(0.45, vivid.hsl.s), l: Math.min(0.66, Math.max(0.48, vivid.hsl.l)) };

  // light: tom claro da própria cor viva (fica em harmonia com a capa)
  const light: Hsl = grayCover
    ? { h: 0, s: 0, l: 0.88 }
    : { h: accent.h, s: Math.min(0.9, accent.s), l: Math.max(LIGHT_MIN_LIGHTNESS, accent.l + 0.22) };

  return { base: hslToHex(base), accent: hslToHex(accent), light: hslToHex(light) };
}

const paletteCache = new Map<string, CoverPalette | null>();

/**
 * Lê a capa e calcula a paleta. Capas salvas no celular (mesma origem do app) sempre podem ser
 * lidas; capas da internet só se o servidor permitir. Sem permissão, devolve `null` e o fundo
 * usa as cores do tema.
 */
export function loadCoverPalette(url: string): Promise<CoverPalette | null> {
  if (!url) return Promise.resolve(null);
  if (paletteCache.has(url)) return Promise.resolve(paletteCache.get(url) ?? null);
  return new Promise((resolve) => {
    const img = new Image();
    if (!url.startsWith('data:') && !url.startsWith('blob:')) img.crossOrigin = 'anonymous';
    img.decoding = 'async';
    const done = (palette: CoverPalette | null) => {
      paletteCache.set(url, palette);
      resolve(palette);
    };
    img.onload = () => {
      try {
        const canvas = document.createElement('canvas');
        canvas.width = COVER_SAMPLE_SIZE;
        canvas.height = COVER_SAMPLE_SIZE;
        const ctx = canvas.getContext('2d', { willReadFrequently: true });
        if (!ctx) return done(null);
        ctx.drawImage(img, 0, 0, COVER_SAMPLE_SIZE, COVER_SAMPLE_SIZE);
        done(extractCoverPalette(ctx.getImageData(0, 0, COVER_SAMPLE_SIZE, COVER_SAMPLE_SIZE).data));
      } catch {
        // capa de outro site sem permissão de leitura: o navegador bloqueia getImageData
        done(null);
      }
    };
    img.onerror = () => done(null);
    img.src = url;
  });
}

/** Só para testes. */
export function clearCoverPaletteCache(): void {
  paletteCache.clear();
}
