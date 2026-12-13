// @vitest-environment jsdom
import { describe, expect, it } from 'vitest';
import {
  MAX_SAVED_RADIO_ITEMS,
  cleanArtistDisplayName,
  readYouTubeMusicQueue,
} from '../../src/android/youtubeMusicQueue.js';

describe('youtubeMusicQueue (Etapa 13.4 — Plano B)', () => {
  it('limpa sufixos comuns de canal e duração do artista', () => {
    expect(cleanArtistDisplayName('Projeto Áudio - Topic • 3:45')).toBe('Projeto Áudio');
    expect(cleanArtistDisplayName('Canal Teste VEVO · 1,2 mi de visualizações')).toBe('Canal Teste');
    expect(cleanArtistDisplayName('Artista Oficial')).toBe('Artista');
  });

  it('extrai fila do YouTube Music com ou sem videoId e ignora duplicatas', () => {
    document.body.innerHTML = `
      <ytmusic-player-queue>
        <ytmusic-player-queue-item selected>
          <span class="song-title">Brisa Sintética</span>
          <span class="byline">Canal Demo - Topic • 3:12</span>
          <img id="img" src="https://lh3.googleusercontent.com/thumb1" />
        </ytmusic-player-queue-item>
        <ytmusic-player-queue-item>
          <a href="/watch?v=next0000002&list=RDAMVMabc12345678">
            <span class="song-title">Madrugada Eco</span>
          </a>
          <span class="byline">Artista Fictício VEVO • 4:05</span>
        </ytmusic-player-queue-item>
        <ytmusic-player-queue-item>
          <a href="/watch?v=next0000002&list=RDAMVMabc12345678">
            <span class="song-title">Madrugada Eco</span>
          </a>
          <span class="byline">Artista Fictício</span>
        </ytmusic-player-queue-item>
        <ytmusic-player-queue-item>
          <span class="song-title">Som Sem Link</span>
          <span class="byline">Banda Demo · 2:50</span>
        </ytmusic-player-queue-item>
      </ytmusic-player-queue>
    `;

    const payload = readYouTubeMusicQueue(document, {
      location: {
        hostname: 'music.youtube.com',
        href: 'https://music.youtube.com/watch?v=abc12345678&list=RDAMVMabc12345678',
      },
    });

    expect(payload).toEqual({
      name: 'Rádio · Brisa Sintética',
      sourceUrl: 'https://music.youtube.com/watch?v=abc12345678&list=RDAMVMabc12345678',
      tracks: [
        {
          title: 'Brisa Sintética',
          artist: 'Canal Demo',
          videoId: 'abc12345678',
          thumbnailUrl: 'https://lh3.googleusercontent.com/thumb1',
        },
        {
          title: 'Madrugada Eco',
          artist: 'Artista Fictício',
          videoId: 'next0000002',
          thumbnailUrl: 'https://i.ytimg.com/vi/next0000002/hqdefault.jpg',
        },
        {
          title: 'Som Sem Link',
          artist: 'Banda Demo',
        },
      ],
    });
  });

  it('retorna null fora do music.youtube.com, com fila vazia e limita em 50 itens', () => {
    document.body.innerHTML = '';
    expect(
      readYouTubeMusicQueue(document, {
        location: { hostname: 'music.youtube.com', href: 'https://music.youtube.com/' },
      }),
    ).toBeNull();

    const rows = Array.from({ length: 65 }, (_, i) => {
      const idx = String(i + 1).padStart(2, '0');
      return `<ytmusic-player-queue-item><a href="/watch?v=vid000000${idx}"><span class="song-title">Faixa ${idx}</span></a><span class="byline">Artista ${idx}</span></ytmusic-player-queue-item>`;
    }).join('');
    document.body.innerHTML = rows;

    expect(
      readYouTubeMusicQueue(document, {
        location: { hostname: 'm.youtube.com', href: 'https://m.youtube.com/watch?v=vid00000001' },
      }),
    ).toBeNull();

    const capped = readYouTubeMusicQueue(document, {
      location: { hostname: 'music.youtube.com', href: 'https://music.youtube.com/watch?v=vid00000001' },
    });
    expect(capped?.tracks).toHaveLength(MAX_SAVED_RADIO_ITEMS);
  });
});
