import { describe, expect, it } from 'vitest';
import {
  EMPTY_LOOP_STATE,
  applyLoopPoint,
  applyTypedLoopTime,
  formatClock,
  formatSectionPoint,
  formatSectionSummary,
  isLoopEngaged,
  isOutsideSection,
  loopStatesEqual,
  normalizeSection,
  parseClock,
  sanitizeLoopState,
  shouldJumpToSectionStart,
} from '../../src/shared/loopRange.js';

describe('normalizeSection', () => {
  it('mantém um trecho válido', () => {
    expect(normalizeSection(10, 30, 200)).toEqual({ start: 10, end: 30 });
  });

  it('troca início e fim quando vêm invertidos', () => {
    expect(normalizeSection(30, 10, 200)).toEqual({ start: 10, end: 30 });
  });

  it('mantém o trecho dentro da música', () => {
    expect(normalizeSection(-5, 500, 200)).toEqual({ start: 0, end: 200 });
  });

  it('garante pelo menos 1 segundo', () => {
    expect(normalizeSection(10, 10.2, 200)).toEqual({ start: 10, end: 11 });
  });

  it('no fim da música, o trecho mínimo recua o início', () => {
    expect(normalizeSection(199.8, 200, 200)).toEqual({ start: 199, end: 200 });
  });

  it('sem duração conhecida, só não deixa ficar negativo', () => {
    expect(normalizeSection(-1, 5000)).toEqual({ start: 0, end: 5000 });
  });

  it('recusa números inválidos ou música curta demais', () => {
    expect(normalizeSection(Number.NaN, 10, 200)).toBeNull();
    expect(normalizeSection(0, 10, 0.5)).toBeNull();
  });
});

describe('shouldJumpToSectionStart e isOutsideSection', () => {
  const section = { start: 10, end: 30 };

  it('volta ao início ao chegar no fim do trecho (com folga de 50 ms)', () => {
    expect(shouldJumpToSectionStart(29.9, section)).toBe(false);
    expect(shouldJumpToSectionStart(29.96, section)).toBe(true);
    expect(shouldJumpToSectionStart(45, section)).toBe(true);
  });

  it('antes do início toca normal', () => {
    expect(shouldJumpToSectionStart(3, section)).toBe(false);
    expect(isOutsideSection(3, section)).toBe(true);
    expect(isOutsideSection(15, section)).toBe(false);
  });

  it('sem trecho nunca pula', () => {
    expect(shouldJumpToSectionStart(100, null)).toBe(false);
    expect(isOutsideSection(100, null)).toBe(false);
  });
});

describe('applyLoopPoint', () => {
  it('marcar início sem fim leva o fim para o final da música', () => {
    const next = applyLoopPoint(EMPTY_LOOP_STATE, 'start', 10, 200);
    expect(next.section).toEqual({ start: 10, end: 200 });
    expect(next.sectionActive).toBe(false);
  });

  it('marcar fim depois do início forma o trecho e liga a repetição', () => {
    const withStart = applyLoopPoint(EMPTY_LOOP_STATE, 'start', 10, 200);
    const next = applyLoopPoint(withStart, 'end', 30, 200);
    expect(next.section).toEqual({ start: 10, end: 30 });
    expect(next.sectionActive).toBe(true);
  });

  it('marcar fim sem início usa o começo da música', () => {
    const next = applyLoopPoint(EMPTY_LOOP_STATE, 'end', 25, 200);
    expect(next.section).toEqual({ start: 0, end: 25 });
  });

  it('marcar início depois do fim antigo leva o fim para o final da música', () => {
    const state = { ...EMPTY_LOOP_STATE, section: { start: 10, end: 30 } };
    expect(applyLoopPoint(state, 'start', 50, 200).section).toEqual({ start: 50, end: 200 });
  });

  it('marcar início antes do fim mantém o fim', () => {
    const state = { ...EMPTY_LOOP_STATE, section: { start: 10, end: 30 } };
    expect(applyLoopPoint(state, 'start', 5, 200).section).toEqual({ start: 5, end: 30 });
  });

  it('não mexe em "Repetir música"', () => {
    const state = { ...EMPTY_LOOP_STATE, repeatTrack: true };
    expect(applyLoopPoint(state, 'end', 30, 200).repeatTrack).toBe(true);
  });

  it('ignora tempo inválido', () => {
    expect(applyLoopPoint(EMPTY_LOOP_STATE, 'start', Number.NaN, 200)).toBe(EMPTY_LOOP_STATE);
  });
});

describe('formatClock e parseClock', () => {
  it('formata minutos e horas', () => {
    expect(formatClock(0)).toBe('0:00');
    expect(formatClock(65.7)).toBe('1:05');
    expect(formatClock(3725)).toBe('1:02:05');
    expect(formatClock(Number.NaN)).toBe('0:00');
    expect(formatClock(-3)).toBe('0:00');
  });

  it('lê segundos soltos, minutos e horas', () => {
    expect(parseClock('65')).toBe(65);
    expect(parseClock(' 1:05 ')).toBe(65);
    expect(parseClock('1:05,5')).toBe(65.5);
    expect(parseClock('1:02:05')).toBe(3725);
  });

  it('recusa textos que não são tempo', () => {
    expect(parseClock('')).toBeNull();
    expect(parseClock('abc')).toBeNull();
    expect(parseClock('1:75')).toBeNull();
    expect(parseClock('1:2:3:4')).toBeNull();
    expect(parseClock('-5')).toBeNull();
    expect(parseClock('1.5:10')).toBeNull();
  });
});

describe('sanitizeLoopState', () => {
  it('qualquer coisa estranha vira desligado', () => {
    expect(sanitizeLoopState(null)).toEqual(EMPTY_LOOP_STATE);
    expect(sanitizeLoopState('ligado')).toEqual(EMPTY_LOOP_STATE);
    expect(sanitizeLoopState({ repeatTrack: 'sim' })).toEqual(EMPTY_LOOP_STATE);
  });

  it('mantém um estado válido e arruma o trecho', () => {
    expect(
      sanitizeLoopState({ repeatTrack: true, section: { start: 30, end: 10 }, sectionActive: true }),
    ).toEqual({ repeatTrack: true, section: { start: 10, end: 30 }, sectionActive: true });
  });

  it('trecho ligado sem trecho marcado fica desligado', () => {
    expect(sanitizeLoopState({ sectionActive: true }).sectionActive).toBe(false);
    expect(sanitizeLoopState({ section: { start: 'a', end: 3 }, sectionActive: true })).toEqual(
      EMPTY_LOOP_STATE,
    );
  });
});

describe('isLoopEngaged e loopStatesEqual', () => {
  it('sabe quando há algo repetindo', () => {
    expect(isLoopEngaged(EMPTY_LOOP_STATE)).toBe(false);
    expect(isLoopEngaged({ ...EMPTY_LOOP_STATE, repeatTrack: true })).toBe(true);
    expect(
      isLoopEngaged({ ...EMPTY_LOOP_STATE, section: { start: 1, end: 3 }, sectionActive: false }),
    ).toBe(false);
    expect(
      isLoopEngaged({ ...EMPTY_LOOP_STATE, section: { start: 1, end: 3 }, sectionActive: true }),
    ).toBe(true);
  });

  it('compara estados pelo conteúdo', () => {
    const a = { repeatTrack: false, section: { start: 1, end: 3 }, sectionActive: true };
    expect(loopStatesEqual(a, { ...a, section: { start: 1, end: 3 } })).toBe(true);
    expect(loopStatesEqual(a, { ...a, section: { start: 1, end: 4 } })).toBe(false);
    expect(loopStatesEqual(EMPTY_LOOP_STATE, { ...EMPTY_LOOP_STATE })).toBe(true);
  });
});

describe('applyTypedLoopTime e formatSectionPoint', () => {
  const state = { repeatTrack: false, section: { start: 10.4, end: 30.2 }, sectionActive: true };

  it('mostra só segundos inteiros e "" sem trecho', () => {
    expect(formatSectionPoint(state, 'start')).toBe('0:10');
    expect(formatSectionPoint(EMPTY_LOOP_STATE, 'end')).toBe('');
  });

  it('texto igual ao mostrado não arredonda o que foi marcado', () => {
    expect(applyTypedLoopTime(state, 'start', ' 0:10 ', 200)).toBeNull();
  });

  it('vazio ou inválido não muda nada', () => {
    expect(applyTypedLoopTime(state, 'end', '', 200)).toBeNull();
    expect(applyTypedLoopTime(state, 'end', 'abc', 200)).toBeNull();
  });

  it('um tempo novo ajusta o ponto e mantém o liga/desliga', () => {
    expect(applyTypedLoopTime(state, 'end', '45', 200)).toEqual({ ...state, section: { start: 10.4, end: 45 } });
    const off = { ...state, sectionActive: false };
    expect(applyTypedLoopTime(off, 'end', '45', 200)?.sectionActive).toBe(false);
  });

  it('digitar o fim sem trecho não liga a repetição sozinho', () => {
    expect(applyTypedLoopTime(EMPTY_LOOP_STATE, 'end', '0:20', 200)).toEqual({
      repeatTrack: false,
      section: { start: 0, end: 20 },
      sectionActive: false,
    });
  });
});

describe('formatSectionSummary', () => {
  it('resume o trecho para o botão fechado', () => {
    expect(formatSectionSummary(EMPTY_LOOP_STATE)).toBe('Escolher');
    const section = { start: 10, end: 30 };
    expect(formatSectionSummary({ repeatTrack: false, section, sectionActive: true })).toBe('0:10–0:30 · ligado');
    expect(formatSectionSummary({ repeatTrack: false, section, sectionActive: false })).toBe('0:10–0:30 · desligado');
  });
});
