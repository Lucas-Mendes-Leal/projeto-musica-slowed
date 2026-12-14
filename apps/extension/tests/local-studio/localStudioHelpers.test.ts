// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { PersonalPlaylistTrack } from '../../src/android/androidBridge';
import type { LocalStudioAudioAdapter } from '../../src/local-studio/localPlayer';
import {
  buildExportFilename,
  buildTrackDisplayFileName,
  decodeFileAndExtractLyrics,
  loadCrossfadeConfig,
  loadLoudnessNormEnabled,
  saveCrossfadeConfig,
  saveLoudnessNormEnabled,
  trackToLazyQueueItem,
} from '../../src/local-studio/localStudioHelpers';
import { resolveQueueItemFile } from '../../src/local-studio/playlistQueue';

function createStubAudioBuffer(durationSeconds = 12): AudioBuffer {
  return {
    sampleRate: 44100,
    numberOfChannels: 2,
    length: 44100 * durationSeconds,
    duration: durationSeconds,
    getChannelData: () => new Float32Array(64),
    copyFromChannel: vi.fn(),
    copyToChannel: vi.fn(),
  } as unknown as AudioBuffer;
}

function createSampleTrack(
  overrides: Partial<PersonalPlaylistTrack> = {},
): PersonalPlaylistTrack {
  return {
    id: 'track-1',
    title: 'Minha Faixa Teste',
    author: 'Autor Local',
    sourceUrl: 'https://www.youtube.com/watch?v=vid01234567',
    videoId: 'vid01234567',
    fileName: 'audio.opus',
    mimeType: 'audio/ogg',
    audioUrl: 'https://slowcore.local/audio/track-1.opus',
    thumbnailUrl: '',
    durationSeconds: 180,
    sizeBytes: 2_500_000,
    addedAtMs: 1_700_000_000_000,
    audioBitrateKbps: 128,
    ...overrides,
  };
}

describe('localStudioHelpers', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    localStorage.clear();
  });

  describe('buildExportFilename', () => {
    it('sanitizes Windows-forbidden characters, collapses whitespace and appends preset/ambience mix', () => {
      expect(
        buildExportFilename(
          '  Demo: Faixa? <Final>*.mp3  ',
          'slowed-reverb',
          'bass-boost',
          'rain',
        ),
      ).toBe('Demo--Faixa---Final--slowed-reverb+bass-boost+rain.wav');
    });

    it('falls back to "musica" when base filename is empty', () => {
      expect(buildExportFilename('.wav', 'nightcore')).toBe('musica-nightcore.wav');
    });
  });

  describe('buildTrackDisplayFileName', () => {
    it('preserves real file extension, strips illegal chars and truncates long titles at 90 chars', () => {
      const longTitle = 'A'.repeat(110) + ':<>?';
      const name = buildTrackDisplayFileName(
        createSampleTrack({ title: longTitle, fileName: 'source.opus' }),
      );
      expect(name).toBe(`${'A'.repeat(90)}.opus`);
    });

    it('defaults extension to m4a and falls back to videoId or musica when title is blank', () => {
      expect(
        buildTrackDisplayFileName(
          createSampleTrack({ title: '   ', fileName: 'sem-extensao', videoId: 'yt999' }),
        ),
      ).toBe('yt999.m4a');

      expect(
        buildTrackDisplayFileName(
          createSampleTrack({ title: '  ', fileName: '', videoId: '' }),
        ),
      ).toBe('musica.m4a');
    });
  });

  describe('storage persistence helpers', () => {
    it('round-trips loudness normalization flag and defaults to true', () => {
      expect(loadLoudnessNormEnabled()).toBe(true);
      saveLoudnessNormEnabled(false);
      expect(loadLoudnessNormEnabled()).toBe(false);
      saveLoudnessNormEnabled(true);
      expect(loadLoudnessNormEnabled()).toBe(true);
    });

    it('round-trips crossfade config and recovers safely from corrupted JSON', () => {
      const defaults = loadCrossfadeConfig();
      expect(defaults).toEqual({ enabled: false, durationSeconds: 4 });

      saveCrossfadeConfig({ enabled: true, durationSeconds: 8 });
      expect(loadCrossfadeConfig()).toEqual({ enabled: true, durationSeconds: 8 });

      localStorage.setItem('slowcore:crossfade:v1', '{invalid-json');
      expect(loadCrossfadeConfig()).toEqual(defaults);
    });
  });

  describe('decodeFileAndExtractLyrics', () => {
    it('uses single-read decodeAudioBuffer path without re-reading file.arrayBuffer()', async () => {
      const rawBytes = new Uint8Array([0x01, 0x02, 0x03]).buffer;
      const arrayBufferSpy = vi.fn().mockResolvedValue(rawBytes);
      const file = new File([rawBytes], 'faixa.mp3', { type: 'audio/mpeg' });
      Object.defineProperty(file, 'arrayBuffer', {
        value: arrayBufferSpy,
        configurable: true,
      });

      const stubBuffer = createStubAudioBuffer();
      const decodeAudioBuffer = vi.fn().mockResolvedValue(stubBuffer);
      const decodeAudioFile = vi.fn();
      const adapter = {
        decodeAudioFile,
        decodeAudioBuffer,
      } as unknown as LocalStudioAudioAdapter;

      const result = await decodeFileAndExtractLyrics(file, adapter);
      expect(result.decoded).toBe(stubBuffer);
      expect(arrayBufferSpy).toHaveBeenCalledTimes(1);
      expect(decodeAudioBuffer).toHaveBeenCalledTimes(1);
      expect(decodeAudioFile).not.toHaveBeenCalled();
    });

    it('throws Aborted before decoding when AbortSignal is already aborted', async () => {
      const rawBytes = new Uint8Array([0x01]).buffer;
      const file = new File([rawBytes], 'faixa.mp3', { type: 'audio/mpeg' });
      Object.defineProperty(file, 'arrayBuffer', {
        value: vi.fn().mockResolvedValue(rawBytes),
        configurable: true,
      });
      const decodeAudioBuffer = vi.fn();
      const adapter = {
        decodeAudioFile: vi.fn(),
        decodeAudioBuffer,
      } as unknown as LocalStudioAudioAdapter;

      const controller = new AbortController();
      controller.abort();

      await expect(
        decodeFileAndExtractLyrics(file, adapter, controller.signal),
      ).rejects.toThrow('Aborted');
      expect(decodeAudioBuffer).not.toHaveBeenCalled();
    });

    it('falls back to decodeAudioFile when adapter has no decodeAudioBuffer', async () => {
      const file = new File([new Uint8Array([0x04])], 'faixa.wav', { type: 'audio/wav' });
      const stubBuffer = createStubAudioBuffer();
      const decodeAudioFile = vi.fn().mockResolvedValue(stubBuffer);
      const adapter = {
        decodeAudioFile,
      } as unknown as LocalStudioAudioAdapter;

      const result = await decodeFileAndExtractLyrics(file, adapter);
      expect(result.decoded).toBe(stubBuffer);
      expect(decodeAudioFile).toHaveBeenCalledWith(file);
    });
  });

  describe('trackToLazyQueueItem', () => {
    it('builds queue item metadata with thumbnail fallback and propagates fetch signal & errors', async () => {
      const track = createSampleTrack({ thumbnailUrl: '', videoId: 'vidXYZ12345' });
      const item = trackToLazyQueueItem(track, 'u1');

      expect(item.id).toBe('playlist-track-1-u1');
      expect(item.file.name).toBe('Minha Faixa Teste.opus');
      expect(item.trackId).toBe('track-1');
      expect(item.author).toBe('Autor Local');
      expect(item.thumbnailUrl).toBe('https://i.ytimg.com/vi/vidXYZ12345/hqdefault.jpg');

      const fetchMock = vi.fn().mockResolvedValue({
        ok: true,
        blob: () => Promise.resolve(new Blob(['audio-data'], { type: 'audio/ogg' })),
      });
      vi.stubGlobal('fetch', fetchMock);

      const controller = new AbortController();
      const resolvedFile = await resolveQueueItemFile(item, controller.signal);
      expect(resolvedFile.name).toBe('Minha Faixa Teste.opus');
      expect(resolvedFile.type).toBe('audio/ogg');
      expect(fetchMock).toHaveBeenCalledWith(track.audioUrl, {
        signal: controller.signal,
      });

      fetchMock.mockResolvedValueOnce({ ok: false, status: 404 });
      await expect(resolveQueueItemFile(item)).rejects.toThrow('HTTP 404');
    });
  });
});
