import { describe, expect, it } from 'vitest';
import {
  EMPTY_SLEEP_TIMER_STATE,
  formatSleepTimerRemaining,
  liveSleepTimerRemainingMs,
  parseCustomSleepMinutes,
  parseSleepTimerJson,
} from '../../src/local-studio/sleepTimer';

describe('sleepTimer (Etapa 14.4)', () => {
  it('interpreta JSON do MediaPlaybackService e calcula tempo restante', () => {
    expect(parseSleepTimerJson('')).toEqual(EMPTY_SLEEP_TIMER_STATE);
    expect(parseSleepTimerJson('{quebrado')).toEqual(EMPTY_SLEEP_TIMER_STATE);
    expect(parseSleepTimerJson('{"mode":"off","active":false}')).toEqual(
      EMPTY_SLEEP_TIMER_STATE,
    );

    const parsed = parseSleepTimerJson(
      JSON.stringify({
        mode: 'duration',
        active: true,
        remainingMs: 95_000,
        totalDurationMs: 900_000,
        fadeStarted: false,
      }),
      10_000,
    );
    expect(parsed.mode).toBe('duration');
    expect(parsed.active).toBe(true);
    expect(liveSleepTimerRemainingMs(parsed, 15_000)).toBe(90_000);
    expect(liveSleepTimerRemainingMs(parsed, 120_000)).toBe(0);

    const endParsed = parseSleepTimerJson(
      JSON.stringify({ mode: 'end-of-track', active: true }),
    );
    expect(endParsed.mode).toBe('end-of-track');
    expect(endParsed.active).toBe(true);
  });

  it('formata contagem regressiva e valida minutos personalizados', () => {
    expect(formatSleepTimerRemaining(0)).toBe('00:00');
    expect(formatSleepTimerRemaining(19_200)).toBe('00:20');
    expect(formatSleepTimerRemaining(899_000)).toBe('14:59');
    expect(formatSleepTimerRemaining(3_600_000)).toBe('1:00:00');

    expect(parseCustomSleepMinutes('0')).toBeNull();
    expect(parseCustomSleepMinutes('-10')).toBeNull();
    expect(parseCustomSleepMinutes('481')).toBeNull();
    expect(parseCustomSleepMinutes('15.5')).toBeNull();
    expect(parseCustomSleepMinutes('45')).toBe(45);
  });
});
