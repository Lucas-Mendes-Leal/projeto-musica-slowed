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
});
