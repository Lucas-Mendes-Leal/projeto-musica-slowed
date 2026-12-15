// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { LyricsPanel } from '../../src/local-studio/components/LyricsPanel';
import {
  getPcBridgeStatus,
  requestAiLyricsFromPc,
  type LyricsProvider,
} from '../../src/local-studio/lyrics';

type Scope = {
  SlowCoreAndroid?: Record<string, unknown>;
  __SLOWCORE_PC_BRIDGE_RESULT__?: (id: string, json: string) => void;
  __SLOWCORE_AI_LYRICS_RESULT__?: (id: string, json: string) => void;
};
const scope = globalThis as unknown as Scope;

const emptyProvider: LyricsProvider = {
  name: 'mock',
  search: vi.fn(async () => ({ ok: true as const, candidates: [] })),
};

const AI_REPLY = JSON.stringify({
  ok: true,
  result: { mode: 'transcribed', syncedLyrics: '[00:01.00]primeiro verso\n[00:04.00]segundo verso', warnings: [] },
});

function renderPanel() {
  render(
    <LyricsPanel
      trackKey="yt_faixa-inventada"
      rawTitle="Banda Falsa - Canção Inventada"
      trackDurationSeconds={200}
      currentTime={0}
      embeddedLyrics={null}
      providerOverride={emptyProvider}
      onSeek={() => {}}
    />,
  );
}

afterEach(() => {
  cleanup();
  localStorage.clear();
  delete scope.SlowCoreAndroid;
  delete scope.__SLOWCORE_PC_BRIDGE_RESULT__;
  delete scope.__SLOWCORE_AI_LYRICS_RESULT__;
  vi.restoreAllMocks();
});

describe('Gerar letra com IA no PC (Etapa 15.4.2)', () => {
  it('fora do APK não aparece', () => {
    expect(getPcBridgeStatus(null).available).toBe(false);
  });

  it('traduz o erro do celular e pede pareamento quando preciso', async () => {
    const bridge = {
      requestAiLyrics: vi.fn((id: string) => {
        queueMicrotask(() =>
          scope.__SLOWCORE_AI_LYRICS_RESULT__?.(
            id,
            JSON.stringify({ ok: false, error: 'Pareie de novo.', needsPairing: true }),
          ),
        );
        return true;
      }),
    };
    await expect(requestAiLyricsFromPc(bridge, 'k', null)).resolves.toEqual({
      ok: false,
      error: 'Pareie de novo.',
      needsPairing: true,
    });
    expect(scope.__SLOWCORE_AI_LYRICS_RESULT__).toBeUndefined();
  });

  it('pareia com o código e salva a letra marcada como gerada por IA', async () => {
    const saved: string[] = [];
    let paired = false;
    const pairPcBridge = vi.fn((id: string, _addr: string, _code: string) => {
      paired = true;
      queueMicrotask(() =>
        scope.__SLOWCORE_PC_BRIDGE_RESULT__?.(id, JSON.stringify({ ok: true, host: '192.168.0.10' })),
      );
      return true;
    });
    const requestAiLyrics = vi.fn((id: string, _key: string, _plain: string, _lang: string) => {
      queueMicrotask(() => scope.__SLOWCORE_AI_LYRICS_RESULT__?.(id, AI_REPLY));
      return true;
    });
    scope.SlowCoreAndroid = {
      loadLyricsJson: () => '',
      saveLyricsJson: (_key: string, json: string) => {
        saved.push(json);
        return true;
      },
      getLyricsSettingsJson: () => '',
      getPcBridgeStatusJson: () => JSON.stringify({ paired, host: paired ? '192.168.0.10' : '' }),
      pairPcBridge,
      requestAiLyrics,
    };
    renderPanel();
    fireEvent.click(await screen.findByRole('button', { name: /Buscar letra|Não é esta/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Gerar com IA no PC' }));
    fireEvent.change(screen.getByLabelText('Código mostrado no PC'), { target: { value: '123 456' } });
    fireEvent.click(screen.getByRole('button', { name: 'Parear' }));

    await waitFor(() => expect(saved.length).toBeGreaterThan(0));
    expect(pairPcBridge).toHaveBeenCalledWith(expect.any(String), '', '123456');
    expect(requestAiLyrics).toHaveBeenCalledWith(expect.any(String), 'yt_faixa-inventada', '', '');
    const record = JSON.parse(saved[saved.length - 1]!) as Record<string, unknown>;
    expect(record.source).toBe('ai-transcribed');
    expect(String(record.syncedLyrics)).toContain('[00:04.00]segundo verso');
    expect(await screen.findByText('Gerada por IA no PC (pode ter erros)')).toBeTruthy();
  });

  it('letra sem tempo já salva: oferece sincronizar e envia o texto', async () => {
    const saved: string[] = [];
    const requestAiLyrics = vi.fn((id: string, _key: string, _plain: string, _lang: string) => {
      queueMicrotask(() =>
        scope.__SLOWCORE_AI_LYRICS_RESULT__?.(
          id,
          JSON.stringify({ ok: true, result: { mode: 'aligned', syncedLyrics: '[00:02.00]primeiro verso' } }),
        ),
      );
      return true;
    });
    scope.SlowCoreAndroid = {
      loadLyricsJson: () =>
        JSON.stringify({
          version: 1,
          trackKey: 'yt_faixa-inventada',
          title: 'Canção Inventada',
          artist: 'Banda Falsa',
          durationSeconds: 200,
          syncedLyrics: null,
          plainLyrics: 'primeiro verso',
          source: 'letras',
          offsetSeconds: 0,
          useDurationRatio: false,
          savedAtMs: 1,
        }),
      saveLyricsJson: (_key: string, json: string) => {
        saved.push(json);
        return true;
      },
      getLyricsSettingsJson: () => '',
      getPcBridgeStatusJson: () => JSON.stringify({ paired: true, host: '192.168.0.10' }),
      requestAiLyrics,
    };
    renderPanel();
    fireEvent.click(await screen.findByRole('button', { name: 'Sincronizar com IA no PC' }));
    await waitFor(() => expect(saved.length).toBeGreaterThan(0));
    expect(requestAiLyrics).toHaveBeenCalledWith(expect.any(String), 'yt_faixa-inventada', 'primeiro verso', '');
    const record = JSON.parse(saved[saved.length - 1]!) as Record<string, unknown>;
    expect(record.source).toBe('ai-aligned');
  });
});
