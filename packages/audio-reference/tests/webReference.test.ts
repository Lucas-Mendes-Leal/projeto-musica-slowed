import { describe, expect, it } from 'vitest';
import { OFFICIAL_PRESETS, SPEED_PRESET_IDS, buildPresetCombinations } from '@slowcore/audio-presets';
import core from '../reference/web-core.json';
import full from '../reference/web-full.json';
import { generateSignal, TEST_SIGNAL_IDS } from '../src/index.js';

interface RenderSummary {
  frames: number;
  seconds: number;
  samplePeakDb: number;
  truePeakDb: number | null;
  rmsDb: [number, number];
  invalidSamples: number;
  hash: string;
}

const renders = core.renders as unknown as Record<string, RenderSummary>;

describe('referência do motor web (N1.2)', () => {
  it('registra o navegador que gerou a referência', () => {
    expect(core.browser).toMatch(/\d+\.\d+\.\d+\.\d+/);
    expect(core.set).toBe('core');
  });

  it('cobre todos os presets oficiais × todos os sinais (44,1 kHz) e velocidades × sinais (48 kHz)', () => {
    for (const p of OFFICIAL_PRESETS) for (const s of TEST_SIGNAL_IDS) expect(renders[`44100/${p.id}/${s}`], `44100/${p.id}/${s}`).toBeDefined();
    for (const id of ['normal', ...SPEED_PRESET_IDS]) for (const s of TEST_SIGNAL_IDS) expect(renders[`48000/${id}/${s}`]).toBeDefined();
    for (const c of buildPresetCombinations()) {
      if (c.speedId === 'normal' || !c.ambienceId) continue;
      expect(renders[`44100/${c.speedId}+${c.ambienceId}/music-hot`]).toBeDefined();
    }
  });

  it('nenhuma saída tem amostra inválida e nenhuma é silêncio', () => {
    for (const [key, r] of Object.entries(renders)) {
      expect(r.invalidSamples, key).toBe(0);
      expect(r.samplePeakDb, key).toBeGreaterThan(-90); // "Debaixo d'Água" corta 10 kHz para ~-62 dB
    }
  });

  it('o preset Normal devolve o sinal sem mudar o tamanho nem o nível', () => {
    for (const s of TEST_SIGNAL_IDS) {
      const r = renders[`44100/normal/${s}`];
      expect(r).toBeDefined();
      if (!r) continue;
      expect(r.frames, s).toBe(generateSignal(s, 44100).channels[0].length);
    }
    expect(renders['44100/normal/sine-1000']?.samplePeakDb).toBeCloseTo(-12.04, 2);
    expect(renders['44100/normal/music']?.samplePeakDb).toBeCloseTo(-3, 2);
  });

  it('a velocidade muda a duração na proporção certa (Slowed fica mais longo, Nightcore mais curto)', () => {
    const base = renders['44100/normal/sweep']?.seconds ?? 0;
    expect(renders['44100/slowed-reverb/sweep']?.seconds ?? 0).toBeGreaterThan(base);
    expect(renders['44100/nightcore/sweep']?.seconds ?? 0).toBeLessThan(base);
  });

  it('segurança (ADR 014, pendência 18.P1): todo preset e mistura fica ≤ -1 dBTP, também com +12 dB', () => {
    const all = full.renders as unknown as Record<string, RenderSummary>;
    expect(Object.keys(all).length).toBeGreaterThan(1100);
    for (const [key, r] of Object.entries(all)) {
      if (key.includes('/normal/')) continue; // Normal = som original, sem cadeia de efeitos
      expect(r.truePeakDb, key).not.toBeNull();
      expect(r.truePeakDb ?? 99, key).toBeLessThanOrEqual(-1);
    }
  });
});
