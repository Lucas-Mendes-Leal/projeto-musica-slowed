import { getPresetById } from '@slowcore/audio-presets';
import { describe, expect, it } from 'vitest';
import type { PersonalPlaylistTrack } from '../../src/android/androidBridge';
import {
  PLAYBACK_RESUME_VERSION,
  buildPlaybackResumeSnapshot,
  buildRestoredQueueState,
  clampResumePosition,
  parsePlaybackResumeJson,
  resolvePlaybackResume,
  type PlaybackResumeEffect,
} from '../../src/local-studio/playbackResume';
import {
  createLazyQueueItem,
  createQueueItems,
  selectIndex,
  shuffleQueue,
  unshuffleQueue,
  type PlaylistQueueState,
  type QueueItem,
} from '../../src/local-studio/playlistQueue';
import { EMPTY_LOOP_STATE } from '../../src/shared/loopRange';

function makeTrack(id: string, title = `Faixa ${id}`): PersonalPlaylistTrack {
  return {
    id,
    title,
    author: `Artista ${id}`,
    durationSeconds: 180,
    sourceUrl: `https://music.youtube.com/watch?v=vid_${id}`,
    videoId: `vid_${id}`,
    fileName: `${id}.m4a`,
    mimeType: 'audio/mp4',
    sizeBytes: 1_500_000,
    addedAtMs: 1_760_000_000_000,
    audioUrl: `https://appassets.androidplatform.net/playlist/${id}.m4a`,
    thumbnailUrl: '',
    audioBitrateKbps: 160,
  };
}

function makeQueueItem(track: PersonalPlaylistTrack, suffix = '0'): QueueItem {
  return createLazyQueueItem(
    `playlist-${track.id}-${suffix}`,
    `${track.title}.m4a`,
    track.mimeType,
    async () => new File(['a'], `${track.title}.m4a`, { type: 'audio/mp4' }),
    { trackId: track.id, author: track.author, videoId: track.videoId },
  );
}

const DEFAULT_EFFECT: PlaybackResumeEffect = {
  mode: 'auto',
  selectedAutoPreset: 'slowed-reverb',
  autoAmbienceId: 'storm',
  autoSecondAmbienceId: null,
  manualSettings: getPresetById('slowed-reverb').settings,
  activeCustomPresetId: null,
};

describe('playbackResume (Etapa 14.3)', () => {
  it('monta retrato de fila salva com aleatório, repetição e efeito, ignorando arquivo avulso', () => {
    const t1 = makeTrack('t1');
    const t2 = makeTrack('t2');
    const t3 = makeTrack('t3');
    const looseFile = new File(['x'], 'avulsa.mp3', { type: 'audio/mpeg' });
    const looseItems = createQueueItems([looseFile]);
    const looseSnapshot = buildPlaybackResumeSnapshot({
      queue: { items: looseItems, currentIndex: 0 },
      positionSeconds: 22.34,
      loopState: EMPTY_LOOP_STATE,
      effect: DEFAULT_EFFECT,
      nowMs: 1_760_000_000_000,
    });
    expect(looseSnapshot).toBeNull();

    const baseQueue: PlaylistQueueState = {
      items: [makeQueueItem(t1, '1'), makeQueueItem(t2, '2'), makeQueueItem(t3, '3')],
      currentIndex: 1,
    };
    const shuffled = shuffleQueue(baseQueue, {
      keepCurrentFirst: true,
      rng: () => 0.1,
    });

    const snapshot = buildPlaybackResumeSnapshot({
      queue: shuffled,
      positionSeconds: 74.56,
      loopState: {
        repeatTrack: true,
        section: { start: 10, end: 35 },
        sectionActive: true,
      },
      effect: {
        ...DEFAULT_EFFECT,
        mode: 'manual',
        manualSettings: getPresetById('nightcore').settings,
      },
      nowMs: 1_760_000_001_000,
    });

    expect(snapshot).not.toBeNull();
    expect(snapshot?.version).toBe(PLAYBACK_RESUME_VERSION);
    expect(snapshot?.currentTrackId).toBe('t2');
    expect(snapshot?.currentIndex).toBe(0);
    expect(snapshot?.positionSeconds).toBe(74.6);
    expect(snapshot?.shuffled).toBe(true);
    expect(snapshot?.originalOrderTrackIds).toEqual(['t1', 't2', 't3']);
    expect(snapshot?.repeatTrack).toBe(true);
    expect(snapshot?.loopSection).toEqual({ start: 10, end: 35 });
    expect(snapshot?.loopSectionActive).toBe(true);
    expect(snapshot?.effect.mode).toBe('manual');
    expect(snapshot?.effect.autoAmbienceId).toBe('storm');
  });

  it('valida JSON e rejeita versões ou estruturas inválidas', () => {
    expect(parsePlaybackResumeJson('')).toBeNull();
    expect(parsePlaybackResumeJson('{quebrado')).toBeNull();
    expect(
      parsePlaybackResumeJson(
        JSON.stringify({
          version: 99,
          queueTrackIds: ['t1'],
          currentTrackId: 't1',
          positionSeconds: 10,
        }),
      ),
    ).toBeNull();
    expect(
      parsePlaybackResumeJson(
        JSON.stringify({
          version: 1,
          queueTrackIds: [],
          currentTrackId: 't1',
          positionSeconds: 10,
        }),
      ),
    ).toBeNull();
  });

  it('resolve restauração mantendo posição quando outra faixa é apagada e ajustando se a faixa ativa sumiu', () => {
    const t1 = makeTrack('t1');
    const t2 = makeTrack('t2');
    const t3 = makeTrack('t3');

    const snapshot = buildPlaybackResumeSnapshot({
      queue: {
        items: [makeQueueItem(t1, '1'), makeQueueItem(t2, '2'), makeQueueItem(t3, '3')],
        currentIndex: 1,
      },
      positionSeconds: 51.2,
      loopState: {
        repeatTrack: true,
        section: { start: 12, end: 24 },
        sectionActive: true,
      },
      effect: DEFAULT_EFFECT,
      nowMs: 1_760_000_002_000,
    })!;

    // Outro item (t3) sumiu: t2 continua ativa com posição e trecho intactos
    const keepActive = resolvePlaybackResume(snapshot, [t1, t2]);
    expect(keepActive).not.toBeNull();
    expect(keepActive?.currentTrack.id).toBe('t2');
    expect(keepActive?.currentIndex).toBe(1);
    expect(keepActive?.positionSeconds).toBe(51.2);
    expect(keepActive?.loopSection).toEqual({ start: 12, end: 24 });
    expect(keepActive?.currentTrackReplaced).toBe(false);
    expect(keepActive?.prunedMissingTracks).toBe(true);

    // Faixa ativa (t2) foi apagada: avança para t3 no segundo 0 e limpa trecho da antiga
    const activeDeleted = resolvePlaybackResume(snapshot, [t1, t3]);
    expect(activeDeleted).not.toBeNull();
    expect(activeDeleted?.currentTrack.id).toBe('t3');
    expect(activeDeleted?.currentIndex).toBe(1);
    expect(activeDeleted?.positionSeconds).toBe(0);
    expect(activeDeleted?.loopSection).toBeNull();
    expect(activeDeleted?.loopSectionActive).toBe(false);
    expect(activeDeleted?.repeatTrack).toBe(true);
    expect(activeDeleted?.currentTrackReplaced).toBe(true);

    // Nenhuma faixa da fila existe mais no aparelho
    expect(resolvePlaybackResume(snapshot, [])).toBeNull();
  });

  it('preserva identidade dos itens ao reconstruir fila embaralhada para desligar aleatório sem erro', () => {
    const t1 = makeTrack('t1');
    const t2 = makeTrack('t2');
    const t3 = makeTrack('t3');
    const originalQueue: PlaylistQueueState = selectIndex(
      {
        items: [makeQueueItem(t1, '1'), makeQueueItem(t2, '2'), makeQueueItem(t3, '3')],
        currentIndex: 0,
      },
      1,
    );
    const shuffled = shuffleQueue(originalQueue, {
      keepCurrentFirst: true,
      rng: () => 0.1,
    });
    const snapshot = buildPlaybackResumeSnapshot({
      queue: shuffled,
      positionSeconds: 18,
      loopState: EMPTY_LOOP_STATE,
      effect: DEFAULT_EFFECT,
      nowMs: 1_760_000_003_000,
    })!;

    const resolved = resolvePlaybackResume(snapshot, [t1, t2, t3])!;
    const restored = buildRestoredQueueState(resolved, (track, key) => makeQueueItem(track, key));

    expect(restored.items.map((item) => item.trackId)).toEqual(snapshot.queueTrackIds);
    expect(restored.originalOrder?.every((orig) => restored.items.includes(orig))).toBe(true);

    const restoredUnshuffled = unshuffleQueue(restored);
    expect(restoredUnshuffled.items.map((item) => item.trackId)).toEqual(['t1', 't2', 't3']);
    expect(restoredUnshuffled.items[restoredUnshuffled.currentIndex]?.trackId).toBe('t2');
  });

  it('limita posição restaurada perto do fim ou acima da duração', () => {
    expect(clampResumePosition(-5, 120)).toBe(0);
    expect(clampResumePosition(60, 120)).toBe(60);
    expect(clampResumePosition(119.7, 120)).toBe(0);
    expect(clampResumePosition(150, 120)).toBe(0);
  });
});
