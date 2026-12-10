import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MediaLoopController } from '../../src/content/loopController.js';

interface MockVideo {
  currentTime: number;
  duration: number;
  paused: boolean;
  ended: boolean;
  loop: boolean;
  play: ReturnType<typeof vi.fn>;
  addEventListener: ReturnType<typeof vi.fn>;
  removeEventListener: ReturnType<typeof vi.fn>;
  emit(type: string): void;
  listenerCount(): number;
}

function createMockVideo(overrides: Partial<Pick<MockVideo, 'currentTime' | 'duration' | 'paused' | 'ended' | 'loop'>> = {}): MockVideo {
  const listeners = new Map<string, Set<() => void>>();
  const video: MockVideo = {
    currentTime: 0,
    duration: 200,
    paused: false,
    ended: false,
    loop: false,
    ...overrides,
    play: vi.fn(() => {
      video.paused = false;
      video.ended = false;
      return Promise.resolve();
    }),
    addEventListener: vi.fn((type: string, cb: () => void) => {
      let set = listeners.get(type);
      if (!set) {
        set = new Set();
        listeners.set(type, set);
      }
      set.add(cb);
    }),
    removeEventListener: vi.fn((type: string, cb: () => void) => {
      listeners.get(type)?.delete(cb);
    }),
    emit(type: string) {
      for (const cb of listeners.get(type) ?? []) cb();
    },
    listenerCount() {
      let total = 0;
      for (const set of listeners.values()) total += set.size;
      return total;
    },
  };
  return video;
}

function attach(controller: MediaLoopController, video: MockVideo): void {
  controller.attachTarget(video as unknown as HTMLMediaElement);
}

describe('MediaLoopController', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  describe('Repetir música', () => {
    it('liga o loop do vídeo e devolve o valor original ao desligar', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo();
      attach(controller, video);

      controller.setLoop({ repeatTrack: true });
      expect(video.loop).toBe(true);

      controller.setLoop({ repeatTrack: false });
      expect(video.loop).toBe(false);
    });

    it('não desliga o "Repetir" que o próprio YouTube já tinha ligado', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ loop: true });
      attach(controller, video);

      controller.setLoop({ repeatTrack: true });
      controller.setLoop({ repeatTrack: false });
      expect(video.loop).toBe(true);
    });

    it('se o vídeo acabar mesmo assim, volta a 0:00 e toca de novo', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 100 });
      attach(controller, video);
      controller.setLoop({ repeatTrack: true });

      video.currentTime = 200;
      video.paused = true;
      video.ended = true;
      video.emit('ended');

      expect(video.currentTime).toBe(0);
      expect(video.play).toHaveBeenCalledTimes(1);
    });

    it('ligar com o vídeo já acabado recomeça na hora', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 200, paused: true, ended: true });
      attach(controller, video);

      controller.setLoop({ repeatTrack: true });

      expect(video.currentTime).toBe(0);
      expect(video.play).toHaveBeenCalledTimes(1);
    });

    it('ligar a menos de 1 s do fim também recomeça; no meio da música não mexe', () => {
      const controller = new MediaLoopController();
      const nearEnd = createMockVideo({ currentTime: 199.5, paused: true });
      attach(controller, nearEnd);
      controller.setLoop({ repeatTrack: true });
      expect(nearEnd.currentTime).toBe(0);

      const other = new MediaLoopController();
      const middle = createMockVideo({ currentTime: 80 });
      attach(other, middle);
      other.setLoop({ repeatTrack: true });
      expect(middle.currentTime).toBe(80);
      expect(middle.play).not.toHaveBeenCalled();
    });

    it('volta a 0:00 antes do fim, para a playlist do YouTube não pular', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 150 });
      attach(controller, video);
      controller.setLoop({ repeatTrack: true });

      video.currentTime = 199.5;
      vi.advanceTimersByTime(50);
      expect(video.currentTime).toBe(199.5);

      video.currentTime = 199.65;
      vi.advanceTimersByTime(50);
      expect(video.currentTime).toBe(0);
    });

    it('sem duração conhecida (ao vivo), não tenta voltar', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 5000, duration: Number.POSITIVE_INFINITY });
      attach(controller, video);
      controller.setLoop({ repeatTrack: true });
      vi.advanceTimersByTime(200);
      expect(video.currentTime).toBe(5000);
    });

    it('desligado, o fim do vídeo segue normal', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 200, paused: true });
      attach(controller, video);

      video.emit('ended');

      expect(video.currentTime).toBe(200);
      expect(video.play).not.toHaveBeenCalled();
    });

    it('trocar de vídeo devolve o loop original ao elemento antigo', () => {
      const controller = new MediaLoopController();
      const first = createMockVideo();
      const second = createMockVideo();
      attach(controller, first);
      controller.setLoop({ repeatTrack: true });

      attach(controller, second);

      expect(first.loop).toBe(false);
      expect(first.listenerCount()).toBe(0);
      expect(second.loop).toBe(true);
    });
  });

  describe('Repetir trecho', () => {
    it('ao chegar no fim do trecho, volta ao início', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 12 });
      attach(controller, video);
      controller.setLoop({ section: { start: 10, end: 30 }, sectionActive: true });

      video.currentTime = 29.5;
      vi.advanceTimersByTime(50);
      expect(video.currentTime).toBe(29.5);

      video.currentTime = 30.02;
      vi.advanceTimersByTime(50);
      expect(video.currentTime).toBe(10);
    });

    it('confere também no timeupdate e depois de arrastar a barra', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 12, paused: true });
      attach(controller, video);
      controller.setLoop({ section: { start: 10, end: 30 }, sectionActive: true });

      video.currentTime = 80;
      video.emit('seeked');
      expect(video.currentTime).toBe(10);

      video.currentTime = 31;
      video.emit('timeupdate');
      expect(video.currentTime).toBe(10);
    });

    it('antes do início do trecho toca normal', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 12 });
      attach(controller, video);
      controller.setLoop({ section: { start: 10, end: 30 }, sectionActive: true });

      video.currentTime = 3;
      vi.advanceTimersByTime(200);
      expect(video.currentTime).toBe(3);
    });

    it('ao ligar o trecho com a música fora dele, vai para o início do trecho', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 90 });
      attach(controller, video);

      controller.setLoop({ section: { start: 10, end: 30 }, sectionActive: true });

      expect(video.currentTime).toBe(10);
    });

    it('marcado mas desligado, não repete', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 12 });
      attach(controller, video);
      controller.setLoop({ section: { start: 10, end: 30 }, sectionActive: false });

      video.currentTime = 31;
      vi.advanceTimersByTime(100);
      expect(video.currentTime).toBe(31);
      expect(video.loop).toBe(false);
    });

    it('trecho que vai até o fim do vídeo volta um pouco antes do fim', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 150 });
      attach(controller, video);
      controller.setLoop({ section: { start: 120, end: 200 }, sectionActive: true });

      video.currentTime = 199.65;
      vi.advanceTimersByTime(50);
      expect(video.currentTime).toBe(120);
    });

    it('ligar o trecho com o vídeo acabado volta ao início dele e toca', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 200, paused: true, ended: true });
      attach(controller, video);

      controller.setLoop({ section: { start: 10, end: 30 }, sectionActive: true });

      expect(video.currentTime).toBe(10);
      expect(video.play).toHaveBeenCalledTimes(1);
    });

    it('se o vídeo acabar com o trecho ligado, volta ao início do trecho', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 150 });
      attach(controller, video);
      controller.setLoop({ section: { start: 120, end: 200 }, sectionActive: true });

      video.currentTime = 200;
      video.paused = true;
      video.emit('ended');

      expect(video.currentTime).toBe(120);
      expect(video.play).toHaveBeenCalled();
    });

    it('para de conferir quando pausa e volta quando toca', () => {
      const setSpy = vi.spyOn(globalThis, 'setInterval');
      const clearSpy = vi.spyOn(globalThis, 'clearInterval');
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 12 });
      attach(controller, video);
      controller.setLoop({ section: { start: 10, end: 30 }, sectionActive: true });
      expect(setSpy).toHaveBeenCalledTimes(1);

      video.paused = true;
      video.emit('pause');
      expect(clearSpy).toHaveBeenCalled();

      video.paused = false;
      video.emit('play');
      expect(setSpy).toHaveBeenCalledTimes(2);
      setSpy.mockRestore();
      clearSpy.mockRestore();
    });
  });

  describe('Marcar início e fim', () => {
    it('usa o tempo atual do vídeo e liga o trecho ao marcar o fim', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 10.4 });
      attach(controller, video);

      let state = controller.markPoint('start');
      expect(state.section).toEqual({ start: 10.4, end: 200 });
      expect(state.sectionActive).toBe(false);

      video.currentTime = 30.2;
      state = controller.markPoint('end');
      expect(state.section).toEqual({ start: 10.4, end: 30.2 });
      expect(state.sectionActive).toBe(true);
      // acabou de marcar o fim: já volta ao início do trecho
      expect(video.currentTime).toBe(10.4);
    });

    it('sem vídeo, não muda nada', () => {
      const controller = new MediaLoopController();
      expect(controller.markPoint('start').section).toBeNull();
      expect(controller.getPlayback()).toBeNull();
    });

    it('informa tempo atual e duração para a interface', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 42, duration: Number.NaN });
      attach(controller, video);
      expect(controller.getPlayback()).toEqual({ currentTime: 42, duration: null });
    });
  });

  describe('Anúncios', () => {
    it('durante o anúncio não repete nada e devolve o loop original', () => {
      const controller = new MediaLoopController();
      const video = createMockVideo({ currentTime: 12 });
      attach(controller, video);
      controller.setLoop({ repeatTrack: true, section: { start: 10, end: 30 }, sectionActive: true });
      expect(video.loop).toBe(true);

      controller.setAdPlaying(true);
      expect(video.loop).toBe(false);

      video.currentTime = 31;
      vi.advanceTimersByTime(100);
      video.emit('timeupdate');
      expect(video.currentTime).toBe(31);

      video.emit('ended');
      expect(video.play).not.toHaveBeenCalled();

      controller.setAdPlaying(false);
      expect(video.loop).toBe(true);
    });
  });

  it('dispose solta o vídeo e devolve o loop original', () => {
    const controller = new MediaLoopController();
    const video = createMockVideo();
    attach(controller, video);
    controller.setLoop({ repeatTrack: true });

    controller.dispose();

    expect(video.loop).toBe(false);
    expect(video.listenerCount()).toBe(0);
    expect(controller.setLoop({ repeatTrack: true }).repeatTrack).toBe(true);
    expect(video.loop).toBe(false);
  });
});
