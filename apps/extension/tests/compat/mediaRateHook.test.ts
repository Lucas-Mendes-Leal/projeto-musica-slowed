import { afterEach, describe, expect, it, vi } from 'vitest';
import { applyCompatMediaRateInPage } from '../../src/compat/mediaRateHook.js';

const HOOK_KEY = '__SLOWCORE_COMPAT_MEDIA_HOOK_V1__';

const origCreateElement = Document.prototype.createElement;
const origWindowAudio = window.Audio;
const origMediaPlay = HTMLMediaElement.prototype.play;
const origCurrentTimeDesc = Object.getOwnPropertyDescriptor(
  HTMLMediaElement.prototype,
  'currentTime',
);
const origPreservesPitchDesc = Object.getOwnPropertyDescriptor(
  HTMLMediaElement.prototype,
  'preservesPitch',
);

function ensurePreservesPitchProp(el: HTMLMediaElement): void {
  if (!('preservesPitch' in el)) {
    let value = true;
    Object.defineProperty(el, 'preservesPitch', {
      configurable: true,
      get: () => value,
      set: (next: boolean) => {
        value = Boolean(next);
      },
    });
  }
}

afterEach(() => {
  const rec = window as unknown as Record<string, { syncTimer?: number | null } | undefined>;
  const activeState = rec[HOOK_KEY];
  if (activeState?.syncTimer != null) {
    window.clearInterval(activeState.syncTimer);
  }
  delete rec[HOOK_KEY];

  Document.prototype.createElement = origCreateElement;
  window.Audio = origWindowAudio;
  HTMLMediaElement.prototype.play = origMediaPlay;
  if (origCurrentTimeDesc) {
    Object.defineProperty(HTMLMediaElement.prototype, 'currentTime', origCurrentTimeDesc);
  }
  if (origPreservesPitchDesc) {
    Object.defineProperty(
      HTMLMediaElement.prototype,
      'preservesPitch',
      origPreservesPitchDesc,
    );
  }
  document.body.innerHTML = '';
  vi.restoreAllMocks();
});

describe('applyCompatMediaRateInPage (MAIN world hook)', () => {
  it('executa isoladamente apos serializacao .toString() sem dependencias externas', () => {
    const standalone = new Function(
      `return (${applyCompatMediaRateInPage.toString()});`,
    )() as typeof applyCompatMediaRateInPage;

    const statusBefore = standalone({ action: 'status' });
    expect(statusBefore).toEqual({
      installed: false,
      speedControlActive: false,
      trackedMediaCount: 0,
    });
    expect(Document.prototype.createElement).toBe(origCreateElement);

    const video = document.createElement('video');
    ensurePreservesPitchProp(video);
    document.body.appendChild(video);

    const applied = standalone({
      action: 'apply',
      active: true,
      playbackRate: 0.85,
      preservePitch: false,
    });
    expect(applied.installed).toBe(true);
    expect(applied.speedControlActive).toBe(true);
    expect(applied.trackedMediaCount).toBe(1);
    expect(video.playbackRate).toBe(0.85);
    expect((video as HTMLMediaElement & { preservesPitch: boolean }).preservesPitch).toBe(
      false,
    );
  });

  it('descobre audio no Shadow DOM e elementos soltos (detached) via createElement, Audio, play e currentTime', () => {
    HTMLMediaElement.prototype.play = vi.fn(async () => undefined);

    // 1. Audio ja criado fora do DOM antes da ativacao (como player do Spotify Web)
    const preExistingDetached = document.createElement('audio');
    ensurePreservesPitchProp(preExistingDetached);

    // 2. Shadow DOM
    const host = document.createElement('div');
    const shadow = host.attachShadow({ mode: 'open' });
    const shadowAudio = document.createElement('audio');
    ensurePreservesPitchProp(shadowAudio);
    shadow.appendChild(shadowAudio);
    document.body.appendChild(host);

    const res = applyCompatMediaRateInPage({
      action: 'apply',
      active: true,
      playbackRate: 1.25,
      preservePitch: false,
    });
    expect(res.speedControlActive).toBe(true);
    expect(shadowAudio.playbackRate).toBe(1.25);

    // 3. Simula player lendo currentTime no audio solto que ja tocava antes
    void preExistingDetached.currentTime;
    expect(preExistingDetached.playbackRate).toBe(1.25);
    expect(
      (preExistingDetached as HTMLMediaElement & { preservesPitch: boolean })
        .preservesPitch,
    ).toBe(false);

    // 4. Audio solto criado depois via createElement
    const createdLater = document.createElement('audio');
    expect(createdLater.playbackRate).toBe(1.25);

    // 5. Audio solto criado via new Audio()
    const constructedLater = new window.Audio();
    expect(constructedLater.playbackRate).toBe(1.25);

    // 6. Elemento extra descoberto ao chamar .play()
    const playTarget = {
      playbackRate: 1,
      preservesPitch: true,
      addEventListener: vi.fn(),
      play: HTMLMediaElement.prototype.play,
      isConnected: false,
      ended: false,
    } as unknown as HTMLMediaElement;
    void playTarget.play();
    expect(playTarget.playbackRate).toBe(1.25);
  });

  it('reaplica taxa em ratechange com trava anti-loop e restaura tudo no release ou Normal', () => {
    const audio = document.createElement('audio');
    ensurePreservesPitchProp(audio);
    document.body.appendChild(audio);

    applyCompatMediaRateInPage({
      action: 'apply',
      active: true,
      playbackRate: 0.8,
      preservePitch: false,
    });

    // Player tenta resetar para 1 -> gancho reaplica 0.8
    audio.playbackRate = 1;
    audio.dispatchEvent(new Event('ratechange'));
    expect(audio.playbackRate).toBe(0.8);

    // Spam de 20 ratechange em <1s -> trava no limite de 12 para evitar loop infinito
    for (let i = 0; i < 20; i += 1) {
      audio.playbackRate = 1;
      audio.dispatchEvent(new Event('ratechange'));
    }
    expect(audio.playbackRate).toBe(1);

    // Reaplica novo preset -> deve voltar a controlar e depois liberar no release
    applyCompatMediaRateInPage({
      action: 'apply',
      active: true,
      playbackRate: 0.85,
      preservePitch: false,
    });
    expect(audio.playbackRate).toBe(0.85);

    const released = applyCompatMediaRateInPage({ action: 'release' });
    expect(released.speedControlActive).toBe(false);
    expect(audio.playbackRate).toBe(1);
    expect(
      (audio as HTMLMediaElement & { preservesPitch: boolean }).preservesPitch,
    ).toBe(true);

    // Apos release, usuario pode mudar velocidade livremente (ex.: 2x) sem interferencia
    audio.playbackRate = 2;
    audio.dispatchEvent(new Event('ratechange'));
    expect(audio.playbackRate).toBe(2);
  });

  it('nao controla playbackRate quando preset ativo for 1.00x com preservePitch=true (ex: Bass Boosted)', () => {
    const audio = document.createElement('audio');
    ensurePreservesPitchProp(audio);
    audio.playbackRate = 2;
    document.body.appendChild(audio);

    const res = applyCompatMediaRateInPage({
      action: 'apply',
      active: true,
      playbackRate: 1,
      preservePitch: true,
    });

    expect(res.installed).toBe(true);
    expect(res.speedControlActive).toBe(false);
    expect(audio.playbackRate).toBe(2);
  });
});
