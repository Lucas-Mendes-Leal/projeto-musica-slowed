import { describe, expect, it } from 'vitest';
import {
  BACKDROP_MAX_STEP_MS,
  createBackdropLoop,
  createFrameThrottle,
  shouldAnimateBackdrop,
  type BackdropFrame,
} from '../../src/local-studio/playerVisual/backdropLoop';
import {
  DEFAULT_COVER_PALETTE,
  extractCoverPalette,
  hslToHex,
  rgbToHsl,
} from '../../src/local-studio/playerVisual/coverPalette';
import {
  DEFAULT_PLAYER_VISUAL_SETTINGS,
  PLAYER_VISUAL_STORAGE_KEY,
  loadPlayerVisualSettings,
  savePlayerVisualSettings,
  sanitizePlayerVisualSettings,
} from '../../src/local-studio/playerVisual/playerVisualSettings';

const ALL_ON = { enabled: true, playing: true, pageVisible: true, onScreen: true, reducedMotion: false };

describe('shouldAnimateBackdrop', () => {
  it('anima só com tudo a favor', () => {
    expect(shouldAnimateBackdrop(ALL_ON)).toBe(true);
  });

  it.each([
    ['fundo desligado', { enabled: false }],
    ['música pausada', { playing: false }],
    ['app minimizado ou tela apagada', { pageVisible: false }],
    ['Player fora da tela', { onScreen: false }],
    ['"Remover animações" do Android', { reducedMotion: true }],
  ])('para com %s', (_label, change) => {
    expect(shouldAnimateBackdrop({ ...ALL_ON, ...change })).toBe(false);
  });
});

describe('createFrameThrottle', () => {
  it('a 60 Hz desenha um quadro a cada dois (~30 por segundo)', () => {
    const throttle = createFrameThrottle();
    const steps = Array.from({ length: 60 }, () => throttle.next(1000 / 60)).filter((s) => s > 0);
    expect(steps.length).toBe(30);
  });

  it('a 120 Hz também fica em ~30 por segundo', () => {
    const throttle = createFrameThrottle();
    const steps = Array.from({ length: 120 }, () => throttle.next(1000 / 120)).filter((s) => s > 0);
    expect(steps.length).toBeGreaterThanOrEqual(29);
    expect(steps.length).toBeLessThanOrEqual(31);
  });

  it('não pula a animação depois de uma pausa longa', () => {
    const throttle = createFrameThrottle();
    expect(throttle.next(5000)).toBe(BACKDROP_MAX_STEP_MS);
  });

  it('ignora tempos inválidos', () => {
    const throttle = createFrameThrottle();
    expect(throttle.next(-5)).toBe(0);
    expect(throttle.next(Number.NaN)).toBe(0);
  });
});

describe('createBackdropLoop', () => {
  function fakeScheduler() {
    let nextHandle = 1;
    const pending = new Map<number, (t: number) => void>();
    return {
      scheduler: {
        requestFrame: (cb: (t: number) => void) => {
          const handle = nextHandle++;
          pending.set(handle, cb);
          return handle;
        },
        cancelFrame: (handle: number) => {
          pending.delete(handle);
        },
      },
      pendingCount: () => pending.size,
      runFrames(count: number, startMs: number, frameMs: number) {
        let t = startMs;
        for (let i = 0; i < count; i++) {
          const callbacks = [...pending.entries()];
          pending.clear();
          for (const [, cb] of callbacks) cb(t);
          t += frameMs;
        }
        return t;
      },
    };
  }

  it('desenha a ~30 por segundo enquanto ativo e para de pedir quadros ao pausar', () => {
    const fake = fakeScheduler();
    const frames: BackdropFrame[] = [];
    const loop = createBackdropLoop((f) => frames.push(f), fake.scheduler);

    expect(fake.pendingCount()).toBe(0);
    loop.setActive(true);
    let t = fake.runFrames(61, 0, 1000 / 60);
    expect(frames.length).toBe(30);
    expect(frames.at(-1)!.elapsedMs).toBeCloseTo(1000, -1);

    loop.setActive(false);
    expect(fake.pendingCount()).toBe(0);
    t = fake.runFrames(30, t, 1000 / 60);
    expect(frames.length).toBe(30);

    // ao voltar, o tempo parado não conta: a animação continua de onde estava
    loop.setActive(true);
    fake.runFrames(3, t + 60_000, 1000 / 60);
    expect(frames.at(-1)!.elapsedMs).toBeLessThan(1100);

    loop.stop();
    expect(fake.pendingCount()).toBe(0);
    loop.setActive(true);
    expect(fake.pendingCount()).toBe(0);
  });
});

function solidPixels(colors: Array<[number, number, number, number]>): Uint8ClampedArray {
  // cada cor com o número de pixels pedido
  const total = colors.reduce((sum, [, , , n]) => sum + n, 0);
  const data = new Uint8ClampedArray(total * 4);
  let i = 0;
  for (const [r, g, b, n] of colors) {
    for (let k = 0; k < n; k++) {
      data[i++] = r;
      data[i++] = g;
      data[i++] = b;
      data[i++] = 255;
    }
  }
  return data;
}

describe('extractCoverPalette', () => {
  it('capa vermelha com detalhe azul: base escura avermelhada e destaque vivo', () => {
    const palette = extractCoverPalette(solidPixels([[200, 30, 30, 1500], [30, 60, 220, 300], [20, 20, 20, 504]]))!;
    const base = rgbToHslHex(palette.base);
    const accent = rgbToHslHex(palette.accent);
    expect(base.l).toBeLessThanOrEqual(0.33);
    expect(hueDistance(base.h, 0)).toBeLessThan(15);
    expect(accent.s).toBeGreaterThan(0.45);
    expect(rgbToHslHex(palette.light).l).toBeGreaterThan(0.7);
  });

  it('a cor de destaque é a mais viva, mesmo ocupando menos espaço', () => {
    const palette = extractCoverPalette(solidPixels([[90, 90, 100, 1800], [240, 180, 20, 300]]))!;
    expect(hueDistance(rgbToHslHex(palette.accent).h, 44)).toBeLessThan(15);
  });

  it('capa preto e branco fica neutra (sem inventar cor)', () => {
    const palette = extractCoverPalette(solidPixels([[10, 10, 10, 1200], [240, 240, 240, 1104]]))!;
    expect(rgbToHslHex(palette.accent).s).toBeLessThan(0.05);
    expect(rgbToHslHex(palette.light).s).toBeLessThan(0.05);
  });

  it('imagem transparente não gera paleta', () => {
    expect(extractCoverPalette(new Uint8ClampedArray(48 * 48 * 4))).toBeNull();
  });

  it('as cores saem em #rrggbb e a paleta padrão é o roxo do tema', () => {
    const palette = extractCoverPalette(solidPixels([[120, 60, 200, 2304]]))!;
    for (const color of Object.values(palette)) expect(color).toMatch(/^#[0-9a-f]{6}$/);
    expect(DEFAULT_COVER_PALETTE.accent).toBe('#8b5cf6');
  });

  it('rgbToHsl e hslToHex ida e volta', () => {
    expect(hslToHex(rgbToHsl(139, 92, 246))).toBe('#8b5cf6');
  });
});

describe('playerVisualSettings', () => {
  function memoryStorage(initial: Record<string, string> = {}) {
    const data = { ...initial };
    return {
      getItem: (key: string) => data[key] ?? null,
      setItem: (key: string, value: string) => {
        data[key] = value;
      },
      data,
    };
  }

  it('padrão é o fundo de antes (classic)', () => {
    expect(loadPlayerVisualSettings(memoryStorage())).toEqual(DEFAULT_PLAYER_VISUAL_SETTINGS);
    expect(DEFAULT_PLAYER_VISUAL_SETTINGS.background).toBe('classic');
  });

  it('salva e lê a escolha', () => {
    const storage = memoryStorage();
    savePlayerVisualSettings({ background: 'palette', maxFps: 12 }, storage);
    expect(JSON.parse(storage.data[PLAYER_VISUAL_STORAGE_KEY] ?? 'null')).toEqual({ background: 'palette', maxFps: 12 });
    expect(loadPlayerVisualSettings(storage).background).toBe('palette');
  });

  it('valor estranho ou JSON quebrado volta ao padrão', () => {
    expect(sanitizePlayerVisualSettings({ background: 'nao-existe' }).background).toBe('classic');
    expect(sanitizePlayerVisualSettings({ maxFps: 999 }).maxFps).toBe(30);
    expect(sanitizePlayerVisualSettings({ maxFps: 1 }).maxFps).toBe(5);
    expect(sanitizePlayerVisualSettings({ maxFps: 'x' }).maxFps).toBe(20);
    expect(loadPlayerVisualSettings(memoryStorage({ [PLAYER_VISUAL_STORAGE_KEY]: '{oops' })).background).toBe('classic');
  });
});

function rgbToHslHex(hex: string) {
  const n = parseInt(hex.slice(1), 16);
  return rgbToHsl(n >> 16, (n >> 8) & 255, n & 255);
}

function hueDistance(a: number, b: number): number {
  const d = Math.abs(a - b) % 360;
  return d > 180 ? 360 - d : d;
}
