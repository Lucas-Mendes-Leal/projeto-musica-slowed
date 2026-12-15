// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { LyricsPanel } from '../../src/local-studio/components/LyricsPanel';
import {
  letrasSearchUrl,
  parseLetrasPickedJson,
  pickLyricsFromLetras,
  type LyricsProvider,
} from '../../src/local-studio/lyrics';

type Scope = {
  SlowCoreAndroid?: Record<string, unknown>;
  __SLOWCORE_LETRAS_PICKED__?: (id: string, json: string | null) => void;
};
const scope = globalThis as unknown as Scope;

const emptyProvider: LyricsProvider = {
  name: 'mock',
  search: vi.fn(async () => ({ ok: true as const, candidates: [] })),
};

function renderPanel() {
  render(
    <LyricsPanel
      trackKey="local:cancao-inventada"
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
  delete scope.__SLOWCORE_LETRAS_PICKED__;
  vi.restoreAllMocks();
});

describe('Procurar no Letras (Etapa 15.6)', () => {
  it('monta a busca do próprio site', () => {
    expect(letrasSearchUrl('Canção Inventada', ' Banda Falsa ')).toBe(
      'https://www.letras.mus.br/?q=Can%C3%A7%C3%A3o%20Inventada%20Banda%20Falsa',
    );
    expect(letrasSearchUrl('', '')).toBe('https://www.letras.mus.br/');
  });

  it('lê o que a tela do APK devolve e ignora resposta vazia', () => {
    expect(parseLetrasPickedJson(JSON.stringify({ title: 'T', artist: 'A', text: ' verso ' }))).toEqual({
      title: 'T',
      artist: 'A',
      text: 'verso',
    });
    expect(parseLetrasPickedJson(null)).toBeNull();
    expect(parseLetrasPickedJson('{"text":"  "}')).toBeNull();
    expect(parseLetrasPickedJson('não é json')).toBeNull();
  });

  it('sem a tela do APK não promete nada; fechar a tela devolve null', async () => {
    expect(pickLyricsFromLetras(null, 'x', 'y')).toBeNull();
    const bridge = {
      openLetrasLyricsPicker: vi.fn((id: string) => {
        queueMicrotask(() => scope.__SLOWCORE_LETRAS_PICKED__?.(id, null));
        return true;
      }),
    };
    await expect(pickLyricsFromLetras(bridge, 'Canção Inventada', 'Banda Falsa')).resolves.toBeNull();
    expect(scope.__SLOWCORE_LETRAS_PICKED__).toBeUndefined();
  });

  it('no APK salva a letra escolhida na página, marcada como Letras.mus.br', async () => {
    const saved: string[] = [];
    const openLetrasLyricsPicker = vi.fn((id: string, _title: string, _artist: string) => {
      queueMicrotask(() =>
        scope.__SLOWCORE_LETRAS_PICKED__?.(
          id,
          JSON.stringify({ title: 'Canção Inventada', artist: 'Banda Falsa', text: 'primeiro verso\nsegundo verso' }),
        ),
      );
      return true;
    });
    scope.SlowCoreAndroid = {
      loadLyricsJson: () => '',
      saveLyricsJson: (_key: string, json: string) => {
        saved.push(json);
        return true;
      },
      getLyricsSettingsJson: () => '',
      openLetrasLyricsPicker,
    };
    renderPanel();
    fireEvent.click(await screen.findByRole('button', { name: /Buscar letra|Não é esta/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Procurar no Letras' }));

    await waitFor(() => expect(saved.length).toBeGreaterThan(0));
    expect(openLetrasLyricsPicker).toHaveBeenCalledWith(expect.any(String), 'Canção Inventada', 'Banda Falsa');
    const record = JSON.parse(saved[saved.length - 1]!) as Record<string, unknown>;
    expect(record.source).toBe('letras');
    expect(record.plainLyrics).toBe('primeiro verso\nsegundo verso');
    expect(record.syncedLyrics).toBeNull();
    expect(await screen.findByText('Letras.mus.br (letra sem tempo)')).toBeTruthy();
  });

  it('no PC abre o site numa aba nova e mostra onde colar', async () => {
    const open = vi.spyOn(window, 'open').mockImplementation(() => null);
    renderPanel();
    fireEvent.click(await screen.findByRole('button', { name: /Buscar letra|Não é esta/ }));
    fireEvent.click(await screen.findByRole('button', { name: 'Procurar no Letras' }));
    expect(open).toHaveBeenCalledWith(
      'https://www.letras.mus.br/?q=Can%C3%A7%C3%A3o%20Inventada%20Banda%20Falsa',
      '_blank',
      'noopener,noreferrer',
    );
    expect(await screen.findByText(/Copie a letra de lá e cole aqui/)).toBeTruthy();
  });
});
