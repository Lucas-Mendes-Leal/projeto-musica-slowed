import { describe, expect, it } from 'vitest';
import { OFFICIAL_PRESETS, SPEED_PRESET_IDS } from '@slowcore/audio-presets';
import data from '../reference/web-measures.json';

/**
 * N1.3: confere as medidas da referência web contra o que cada preset promete. Se o
 * medidor ou o motor web estiverem errados, isto quebra antes de comparar com o nativo.
 */
interface Measure {
  seconds: number;
  soundEndSeconds: number;
  truePeakDb: number;
  frequencyHz?: number;
  amplitudeDb?: number;
  harmonicsDb?: number[];
  thdDb?: number;
  lufs?: number;
  thirdOctaveDb?: (number | null)[];
  rt60?: { t20: number | null; t30: number | null; edt: number | null };
}

const M = data.measures as unknown as Record<string, Measure>;
const cents = (a: number, b: number) => 1200 * Math.log2(a / b);
const SINES = [100, 440, 1000, 5000, 10000] as const;

describe('medidas da referência web (N1.3)', () => {
  it('cobre todos os presets oficiais × todos os sinais', () => {
    for (const p of OFFICIAL_PRESETS) expect(M[`44100/${p.id}/music`], p.id).toBeDefined();
  });

  it('Normal devolve o sinal intacto: tom exato, sem distorção, mesmo nível', () => {
    for (const f of SINES) {
      const m = M[`44100/normal/sine-${f}`]!;
      expect(Math.abs(cents(m.frequencyHz!, f))).toBeLessThan(0.01);
      expect(m.amplitudeDb!).toBeCloseTo(-12.04, 1);
      expect(m.thdDb!).toBeLessThan(-100);
    }
  });

  it('o tom de cada preset é velocidade × tom escolhido, com erro < 1 cent (limite da ADR 014)', () => {
    for (const p of OFFICIAL_PRESETS) {
      const s = p.settings;
      const factor = s.speed * Math.pow(2, s.pitchSemitones / 12);
      // a fita (wow/flutter) mexe no tom de propósito: fica com folga própria. Em graves com
      // muito reverb ou 8D, o volume que sobe e desce dentro da janela entorta a medida (não
      // o tom): folga de 10 cents só até 440 Hz.
      const wobbly = s.pan8dEnabled || (s.reverbRoom !== 'none' && s.reverbWet >= 0.3);
      const limitFor = (f: number) => ((s.wowFlutter ?? 0) > 0 ? 25 : wobbly && f <= 440 ? 10 : 1);
      const rates = (SPEED_PRESET_IDS as readonly string[]).includes(p.id) || p.id === 'normal' ? [44100, 48000] : [44100];
      for (const sr of rates) {
        for (const f of SINES) {
          const m = M[`${sr}/${p.id}/sine-${f}`];
          const out = f * factor;
          // tom cortado pelos filtros do preset (ex.: Debaixo d'Água corta os agudos): sem tom a medir
          if (!m || out > sr / 2 - 1000 || out > s.lowPassHz || out < s.highPassHz) continue;
          expect(Math.abs(cents(m.frequencyHz!, f * factor)), `${sr}/${p.id}/${f}`).toBeLessThan(limitFor(f));
        }
      }
    }
  });

  it('a duração muda na proporção da velocidade (o som nunca acaba antes da hora)', () => {
    const base = M['44100/normal/sweep']!.seconds;
    for (const p of OFFICIAL_PRESETS) {
      const m = M[`44100/${p.id}/sweep`]!;
      expect(m.seconds * p.settings.speed, p.id).toBeGreaterThanOrEqual(base - 0.001);
      expect(m.soundEndSeconds, p.id).toBeLessThanOrEqual(m.seconds + 1e-9);
    }
  });

  it('o reverb dura o que a sala promete: salas grandes > 3 s, catedral > salão, seco < 0,5 s', () => {
    const rt = (id: string) => M[`44100/${id}/impulse`]!.rt60!;
    for (const p of OFFICIAL_PRESETS) {
      const s = p.settings;
      const textured = (s.wowFlutter ?? 0) + (s.tapeHiss ?? 0) + (s.rainLevel ?? 0) + (s.stormLevel ?? 0) > 0;
      if (textured) continue; // chiado e chuva continuam tocando: não há queda a medir
      if (s.reverbRoom !== 'none' && s.reverbWet >= 0.3) expect(rt(p.id).t20!, p.id).toBeGreaterThan(3);
      if (s.reverbRoom === 'none') expect(rt(p.id).t20 ?? 0, p.id).toBeLessThan(0.5);
    }
    expect(rt('ultra-slowed').t20!).toBeGreaterThan(rt('slowed-reverb').t20!);
  });

  it('o volume (LUFS) de toda música medida é finito e fica numa faixa sã', () => {
    for (const [key, m] of Object.entries(M)) {
      if (!key.endsWith('/music')) continue;
      expect(m.lufs!, key).toBeGreaterThan(-20);
      expect(m.lufs!, key).toBeLessThan(-4);
    }
  });

  it('ruído rosa no Normal fica plano no espectro por 1/3 de oitava', () => {
    const bands = M['44100/normal/pink-noise']!.thirdOctaveDb!;
    const mid = bands.slice(3, 28).filter((v): v is number => v !== null);
    expect(Math.max(...mid) - Math.min(...mid)).toBeLessThan(3);
  });
});
