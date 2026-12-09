// @vitest-environment jsdom
import { describe, expect, it, vi } from 'vitest';
import { combinePresets, getPresetById } from '@slowcore/audio-presets';
import {
  HandoffResumeTracker,
  autoplayFirstResult,
  consumeHandoff,
  findFirstResultLink,
  resumeIfSameTrack,
} from '../../src/android/handoffPreset';

const bridgeWith = (payload: unknown) => ({
  consumePendingHandoff: vi.fn(() => (typeof payload === 'string' ? payload : JSON.stringify(payload))),
});

describe('consumeHandoff (Bolha → aba web, Etapa 5C.1)', () => {
  it('lê preset, autoplay e ponto de retomada pedidos pela Bolha', () => {
    const bridge = bridgeWith({
      presetId: 'nightcore',
      autoplayFirstResult: true,
      resumeAtMs: 83_830,
      expectedDurationMs: 270_000,
    });
    const request = consumeHandoff(bridge, 'https://music.youtube.com/search?q=x');

    expect(bridge.consumePendingHandoff).toHaveBeenCalledTimes(1);
    expect(bridge.consumePendingHandoff).toHaveBeenCalledWith('https://music.youtube.com/search?q=x');
    expect(request?.settings).toEqual({ ...getPresetById('nightcore').settings, enabled: true });
    expect(request?.settings.speed).toBeGreaterThan(1);
    expect(request?.autoplayFirstResult).toBe(true);
    expect(request?.resumeAtSec).toBeCloseTo(83.83);
    expect(request?.expectedDurationSec).toBe(270);
  });

  it('sem busca nem posição: só o preset', () => {
    const request = consumeHandoff(bridgeWith({ presetId: 'slowed-reverb' }));
    expect(request?.autoplayFirstResult).toBe(false);
    expect(request?.resumeAtSec).toBeNull();
    expect(request?.expectedDurationSec).toBeNull();
  });

  it('leva o ambiente escolhido na Bolha junto com a velocidade (Etapa 6.5)', () => {
    const request = consumeHandoff(bridgeWith({ presetId: 'slowed-reverb', ambienceId: 'underwater' }));
    expect(request?.settings).toEqual({ ...combinePresets('slowed-reverb', 'underwater'), enabled: true });
    expect(request?.settings.ambienceId).toBe('underwater');
  });

  it('leva os 2 ambientes da Bolha e descarta par que nao combina (Fase 8)', () => {
    const both = consumeHandoff(
      bridgeWith({ presetId: 'slowed-reverb', ambienceId: 'rain', secondAmbienceId: 'bass-boost' }),
    );
    expect(both?.settings).toEqual({
      ...combinePresets('slowed-reverb', 'bass-boost', 'rain'),
      enabled: true,
    });
    const blocked = consumeHandoff(
      bridgeWith({ presetId: 'nightcore', ambienceId: 'underwater', secondAmbienceId: 'rain' }),
    );
    expect(blocked?.settings).toEqual({ ...combinePresets('nightcore', 'underwater'), enabled: true });
    const junk = consumeHandoff(
      bridgeWith({ presetId: 'nightcore', ambienceId: 'lofi', secondAmbienceId: 'nightcore' }),
    );
    expect(junk?.settings.secondAmbienceId).toBeUndefined();
  });

  it('ignora ambiente invalido ou com preset que nao e de velocidade', () => {
    const bad = consumeHandoff(bridgeWith({ presetId: 'nightcore', ambienceId: 'nightcore' }));
    expect(bad?.settings).toEqual({ ...getPresetById('nightcore').settings, enabled: true });
    const notSpeed = consumeHandoff(bridgeWith({ presetId: 'lofi', ambienceId: 'underwater' }));
    expect(notSpeed?.settings).toEqual({ ...getPresetById('lofi').settings, enabled: true });
  });

  it('ignora quando não há pedido, o app é antigo ou não existe ponte', () => {
    expect(consumeHandoff(bridgeWith(''))).toBeNull();
    expect(consumeHandoff({})).toBeNull();
    expect(consumeHandoff(null)).toBeNull();
  });

  it('recusa JSON inválido, ids desconhecidos, "custom" e "normal"', () => {
    expect(consumeHandoff(bridgeWith('{quebrado'))).toBeNull();
    expect(consumeHandoff(bridgeWith('"nightcore"'))).toBeNull();
    for (const presetId of ['hack', 'custom', 'normal', ' ', 'NIGHTCORE']) {
      expect(consumeHandoff(bridgeWith({ presetId }))).toBeNull();
    }
  });

  it('descarta ponto de retomada sem duração ou fora da faixa', () => {
    expect(consumeHandoff(bridgeWith({ presetId: 'nightcore', resumeAtMs: 5000 }))?.resumeAtSec).toBeNull();
    expect(
      consumeHandoff(bridgeWith({ presetId: 'nightcore', resumeAtMs: 9000, expectedDurationMs: 8000 }))?.resumeAtSec,
    ).toBeNull();
  });

  it('não quebra a página se a ponte falhar', () => {
    const bridge = {
      consumePendingHandoff: () => {
        throw new Error('ponte indisponível');
      },
    };
    expect(consumeHandoff(bridge)).toBeNull();
  });
});

function buildDoc(html: string): Document {
  return new DOMParser().parseFromString(`<body>${html}</body>`, 'text/html');
}

describe('findFirstResultLink', () => {
  it('YouTube Music: primeiro link de vídeo dos resultados', () => {
    const doc = buildDoc(`
      <a href="watch?v=fora">fora dos resultados</a>
      <ytmusic-tabbed-search-results-renderer>
        <ytmusic-card-shelf-renderer><a href="watch?v=top1">Top</a></ytmusic-card-shelf-renderer>
        <a href="watch?v=segundo">2</a>
      </ytmusic-tabbed-search-results-renderer>`);
    const link = findFirstResultLink(doc, { hostname: 'music.youtube.com', pathname: '/search' });
    expect(link?.getAttribute('href')).toBe('watch?v=top1');
  });

  it('YouTube: pula anúncios e Shorts', () => {
    const doc = buildDoc(`
      <ytm-promoted-sparkles-web-renderer><a href="/watch?v=anuncio">ad</a></ytm-promoted-sparkles-web-renderer>
      <ytm-reel-shelf-renderer><a href="/watch?v=short">short</a></ytm-reel-shelf-renderer>
      <ytm-media-item><a href="/watch?v=certo&list=RD">certo</a></ytm-media-item>`);
    const link = findFirstResultLink(doc, { hostname: 'm.youtube.com', pathname: '/results' });
    expect(link?.getAttribute('href')).toBe('/watch?v=certo&list=RD');
  });

  it('não age fora das páginas de busca', () => {
    const doc = buildDoc('<ytmusic-tabbed-search-results-renderer><a href="watch?v=x">x</a></ytmusic-tabbed-search-results-renderer>');
    expect(findFirstResultLink(doc, { hostname: 'music.youtube.com', pathname: '/watch' })).toBeNull();
    expect(findFirstResultLink(doc, { hostname: 'soundcloud.com', pathname: '/search' })).toBeNull();
  });
});

describe('autoplayFirstResult', () => {
  const searchLoc = () => ({ hostname: 'music.youtube.com', pathname: '/search', assign: vi.fn() });

  function addResult(doc: Document, onClick: () => void): void {
    const link = doc.createElement('a');
    link.setAttribute('href', 'watch?v=tarde');
    link.addEventListener('click', (event) => {
      event.preventDefault();
      onClick();
    });
    doc.querySelector('ytmusic-tabbed-search-results-renderer')?.appendChild(link);
  }

  it('espera o resultado aparecer, clica e confirma que a música abriu', async () => {
    vi.useFakeTimers();
    const doc = buildDoc('<ytmusic-tabbed-search-results-renderer></ytmusic-tabbed-search-results-renderer>');
    const loc = searchLoc();
    const promise = autoplayFirstResult({ doc, loc, intervalMs: 100, timeoutMs: 5000 });

    const click = vi.fn(() => {
      loc.pathname = '/watch';
    });
    addResult(doc, click);

    await vi.advanceTimersByTimeAsync(300);
    await expect(promise).resolves.toBe(true);
    expect(click).toHaveBeenCalledTimes(1);
    expect(loc.assign).not.toHaveBeenCalled();
    vi.useRealTimers();
  });

  it('clica de novo quando o site ainda não estava pronto e por fim abre o link direto', async () => {
    vi.useFakeTimers();
    const doc = buildDoc('<ytmusic-tabbed-search-results-renderer></ytmusic-tabbed-search-results-renderer>');
    const loc = searchLoc();
    const click = vi.fn(); // o site ignora os cliques
    addResult(doc, click);
    const promise = autoplayFirstResult({ doc, loc, intervalMs: 100, retryAfterMs: 1000, timeoutMs: 8000 });

    await vi.advanceTimersByTimeAsync(2500);
    await expect(promise).resolves.toBe(true);
    expect(click).toHaveBeenCalledTimes(2);
    expect(loc.assign).toHaveBeenCalledTimes(1);
    expect(String(loc.assign.mock.calls[0]?.[0])).toContain('watch?v=tarde');
    vi.useRealTimers();
  });

  it('desiste depois do tempo limite', async () => {
    vi.useFakeTimers();
    const promise = autoplayFirstResult({ doc: buildDoc(''), loc: searchLoc(), intervalMs: 100, timeoutMs: 500 });
    await vi.advanceTimersByTimeAsync(600);
    await expect(promise).resolves.toBe(false);
    vi.useRealTimers();
  });
});

describe('resumeIfSameTrack', () => {
  const request = { resumeAtSec: 83.8, expectedDurationSec: 270 };

  it('retoma quando a duração bate (mesma gravação)', () => {
    const video = { duration: 271.5, currentTime: 0 };
    expect(resumeIfSameTrack(video, request)).toBe(true);
    expect(video.currentTime).toBeCloseTo(83.8);
  });

  it('começa do zero em versão com duração diferente ou sem duração ainda', () => {
    const otherVersion = { duration: 230, currentTime: 0 };
    expect(resumeIfSameTrack(otherVersion, request)).toBe(false);
    expect(otherVersion.currentTime).toBe(0);
    expect(resumeIfSameTrack({ duration: Number.NaN, currentTime: 0 }, request)).toBe(false);
    expect(resumeIfSameTrack({ duration: 271, currentTime: 0 }, { resumeAtSec: null, expectedDurationSec: null })).toBe(
      false,
    );
  });
});

describe('HandoffResumeTracker', () => {
  const request = { resumeAtSec: 83.8, expectedDurationSec: 270 };

  it('espera o anúncio terminar e retoma a música uma única vez', () => {
    const tracker = new HandoffResumeTracker(request, () => 0);
    const video = { duration: 15, currentTime: 2 };

    expect(tracker.update({ videoKey: 'ad', adPlaying: true, video })).toBe(false);
    expect(video.currentTime).toBe(2);

    // fim do anúncio, metadados da música ainda não chegaram (duração antiga)
    expect(tracker.update({ videoKey: 'musica', adPlaying: false, video })).toBe(false);

    video.duration = 270.5;
    video.currentTime = 0.4;
    expect(tracker.update({ videoKey: 'musica', adPlaying: false, video })).toBe(true);
    expect(video.currentTime).toBeCloseTo(83.8);
    expect(tracker.finished).toBe(true);

    video.currentTime = 10;
    expect(tracker.update({ videoKey: 'musica', adPlaying: false, video })).toBe(false);
    expect(video.currentTime).toBe(10);
  });

  it('desiste se o usuário trocar de música ou passar do tempo limite', () => {
    const video = { duration: 230, currentTime: 0 };
    const tracker = new HandoffResumeTracker(request, () => 0);
    tracker.update({ videoKey: 'versao-diferente', adPlaying: false, video });
    tracker.update({ videoKey: 'outra', adPlaying: false, video: { duration: 270, currentTime: 0 } });
    expect(tracker.finished).toBe(true);

    let now = 0;
    const late = new HandoffResumeTracker(request, () => now, 1000);
    now = 2000;
    expect(late.update({ videoKey: 'musica', adPlaying: false, video: { duration: 270, currentTime: 0 } })).toBe(false);
    expect(late.finished).toBe(true);
  });

  it('sem ponto de retomada não faz nada', () => {
    const tracker = new HandoffResumeTracker({ resumeAtSec: null, expectedDurationSec: null });
    expect(tracker.finished).toBe(true);
  });
});
