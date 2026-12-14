import { describe, expect, it, vi } from 'vitest';
import {
  createPlayHistoryTracker,
  shouldCountLocalPlay,
} from '../../src/local-studio/playHistoryTracker';

describe('playHistoryTracker (Etapa 13.2)', () => {
  it('aplica a regra de 30 s ou metade da duração para faixas curtas', () => {
    expect(shouldCountLocalPlay(0, 180)).toBe(false);
    expect(shouldCountLocalPlay(29.5, 180)).toBe(false);
    expect(shouldCountLocalPlay(30, 180)).toBe(true);

    // Faixa curta (40 s): metade é 20 s
    expect(shouldCountLocalPlay(19.9, 40)).toBe(false);
    expect(shouldCountLocalPlay(20, 40)).toBe(true);

    // Duração desconhecida (0 s): exige 30 s
    expect(shouldCountLocalPlay(25, 0)).toBe(false);
    expect(shouldCountLocalPlay(30, 0)).toBe(true);
  });

  it('conta exatamente uma vez por carregamento após 30 s ativos ignorando seeks e pausas', () => {
    const onCounted = vi.fn();
    const tracker = createPlayHistoryTracker(onCounted);

    tracker.setActiveTrack('track-1');
    tracker.onPlayerState({ isPlaying: true, currentTime: 0, duration: 180 });

    // Avança 10 s em ticks normais
    for (const t of [3, 6, 9, 10]) {
      tracker.onPlayerState({ isPlaying: true, currentTime: t, duration: 180 });
    }
    expect(tracker.getElapsedActiveSeconds()).toBeCloseTo(10, 5);
    expect(onCounted).not.toHaveBeenCalled();

    // Seek manual para frente (+40 s) não soma ao tempo ativo
    tracker.onPlayerState({ isPlaying: true, currentTime: 50, duration: 180 });
    expect(tracker.getElapsedActiveSeconds()).toBeCloseTo(10, 5);
    expect(onCounted).not.toHaveBeenCalled();

    // Pausa e retomada também não somam salto durante pausa
    tracker.onPlayerState({ isPlaying: false, currentTime: 50, duration: 180 });
    tracker.onPlayerState({ isPlaying: true, currentTime: 60, duration: 180 });
    expect(tracker.getElapsedActiveSeconds()).toBeCloseTo(10, 5);

    // Completa os 20 s restantes até atingir 30 s ativos
    for (let t = 63; t <= 81; t += 3) {
      tracker.onPlayerState({ isPlaying: true, currentTime: t, duration: 180 });
    }
    expect(onCounted).toHaveBeenCalledTimes(1);
    expect(onCounted).toHaveBeenCalledWith('track-1');

    // Mais reprodução da mesma faixa carregada não conta de novo
    tracker.onPlayerState({ isPlaying: true, currentTime: 84, duration: 180 });
    tracker.onPlayerState({ isPlaying: true, currentTime: 87, duration: 180 });
    expect(onCounted).toHaveBeenCalledTimes(1);

    // Novo carregamento da faixa recomeça a contagem
    tracker.setActiveTrack('track-1');
    expect(tracker.getElapsedActiveSeconds()).toBe(0);
  });

  it('usa metade da duração em faixas menores que 60 s e ignora faixas sem trackId', () => {
    const onCounted = vi.fn();
    const tracker = createPlayHistoryTracker(onCounted);

    tracker.setActiveTrack(null);
    tracker.onPlayerState({ isPlaying: true, currentTime: 0, duration: 40 });
    tracker.onPlayerState({ isPlaying: true, currentTime: 4, duration: 40 });
    expect(onCounted).not.toHaveBeenCalled();

    tracker.setActiveTrack('short-track');
    tracker.onPlayerState({ isPlaying: true, currentTime: 0, duration: 40 });
    for (let t = 4; t <= 20; t += 4) {
      tracker.onPlayerState({ isPlaying: true, currentTime: t, duration: 40 });
    }
    expect(onCounted).toHaveBeenCalledTimes(1);
    expect(onCounted).toHaveBeenCalledWith('short-track');
  });

  it('acumula tempo real após 30 s, respeita velocidade (0.80x / 1.25x), separa troca de efeito e não conta seeks ou loops (Etapa 14.6)', () => {
    const onCounted = vi.fn();
    const flushes: Array<{
      trackId: string;
      effectId: string;
      effectLabel: string;
      listenedSeconds: number;
      incrementPlayCount: boolean;
    }> = [];

    const tracker = createPlayHistoryTracker(onCounted, {
      onListeningFlush: (ev) => flushes.push(ev),
      flushIntervalSeconds: 15,
    });

    tracker.setActiveTrack('trk-real');
    tracker.setActiveEffect({ effectId: 'slowed-reverb', effectLabel: 'Slowed + Reverb' });
    tracker.onPlayerState({ isPlaying: true, currentTime: 0, duration: 240, playbackRate: 0.8 });

    // Avança 12 s na música a 0.80x -> 12 / 0.8 = 15 s reais ouvidos (deve fazer flush de 15 s)
    for (let t = 4; t <= 12; t += 4) {
      tracker.onPlayerState({ isPlaying: true, currentTime: t, duration: 240, playbackRate: 0.8 });
    }
    expect(flushes.length).toBe(1);
    expect(flushes[0]).toEqual({
      trackId: 'trk-real',
      effectId: 'slowed-reverb',
      effectLabel: 'Slowed + Reverb',
      listenedSeconds: 15,
      incrementPlayCount: false,
    });

    // Seek manual para frente (+120 s) não pode inflar o histórico
    tracker.onPlayerState({ isPlaying: true, currentTime: 132, duration: 240, playbackRate: 0.8 });
    // Volta em loop (132 -> 40) também não soma nem zera o já contado
    tracker.onPlayerState({ isPlaying: true, currentTime: 40, duration: 240, playbackRate: 0.8 });
    expect(flushes.length).toBe(1);

    // Continua mais 18 s de faixa (40 -> 58): 18 / 0.8 = 22.5 s reais + atinge threshold 30 s da música
    for (let t = 43; t <= 58; t += 3) {
      tracker.onPlayerState({ isPlaying: true, currentTime: t, duration: 240, playbackRate: 0.8 });
    }
    expect(onCounted).toHaveBeenCalledTimes(1);
    const totalSlowedAfter30 = flushes
      .filter((f) => f.effectId === 'slowed-reverb')
      .reduce((acc, f) => acc + f.listenedSeconds, 0);
    expect(totalSlowedAfter30).toBeGreaterThanOrEqual(36);
    expect(totalSlowedAfter30).toBeLessThanOrEqual(38);
    expect(flushes.some((f) => f.incrementPlayCount)).toBe(true);

    // Mais 12 s contínuos em Slowed -> não trava após 30 s!
    for (let t = 61; t <= 70; t += 3) {
      tracker.onPlayerState({ isPlaying: true, currentTime: t, duration: 240, playbackRate: 0.8 });
    }

    // Troca no meio da música para Nightcore (1.25x): descarrega o resto de Slowed ANTES de mudar
    const countBeforeSwitch = flushes.length;
    tracker.setActiveEffect({ effectId: 'nightcore', effectLabel: 'Nightcore' });
    expect(flushes.length).toBe(countBeforeSwitch + 1);
    expect(flushes[flushes.length - 1]!.effectId).toBe('slowed-reverb');

    // Agora toca 15 s na música em 1.25x -> 15 / 1.25 = 12 s reais; pausa descarrega ~12 s em Nightcore
    for (let t = 73; t <= 85; t += 3) {
      tracker.onPlayerState({ isPlaying: true, currentTime: t, duration: 240, playbackRate: 1.25 });
    }
    tracker.onPlayerState({ isPlaying: false, currentTime: 85, duration: 240, playbackRate: 1.25 });

    const nightcoreSeconds = flushes
      .filter((f) => f.effectId === 'nightcore')
      .reduce((acc, f) => acc + f.listenedSeconds, 0);
    expect(nightcoreSeconds).toBe(12);

    // Chamar flush() duas vezes seguidas depois de pausado não pode duplicar segundos
    const countAfterPause = flushes.length;
    expect(tracker.flush()).toBe(false);
    expect(tracker.flush()).toBe(false);
    expect(flushes.length).toBe(countAfterPause);
  });
});
