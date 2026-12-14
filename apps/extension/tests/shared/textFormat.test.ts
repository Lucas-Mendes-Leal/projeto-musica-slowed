import { describe, expect, it } from 'vitest';
import {
  formatMinutesSeconds,
  normalizeComparisonText,
  normalizeSearchText,
  resolveTrackThumbnailUrl,
  stripAudioExtension,
  stripDiacritics,
} from '../../src/shared/textFormat';

describe('shared/textFormat', () => {
  describe('stripAudioExtension', () => {
    it('removes common audio extensions while preserving interior dots', () => {
      expect(stripAudioExtension('faixa.m4a')).toBe('faixa');
      expect(stripAudioExtension('Pt. 2 - Demo.opus')).toBe('Pt. 2 - Demo');
      expect(stripAudioExtension('album.2025.flac')).toBe('album.2025');
    });

    it('keeps original name when there is no extension or stripping would leave empty', () => {
      expect(stripAudioExtension('Faixa sem extensao')).toBe('Faixa sem extensao');
      expect(stripAudioExtension('.mp3')).toBe('.mp3');
      expect(stripAudioExtension('')).toBe('');
    });
  });

  describe('diacritics and search/comparison normalization', () => {
    it('strips Portuguese accents and trims search terms case-insensitively', () => {
      expect(stripDiacritics('Canção Açaí — Versão #1')).toBe('Cancao Acai — Versao #1');
      expect(normalizeSearchText('  Música Açaí — Versão #1!  ')).toBe(
        'musica acai — versao #1!',
      );
    });

    it('collapses punctuation and extra whitespace in comparison mode', () => {
      expect(normalizeComparisonText('  Música Açaí — Versão #1!  ')).toBe(
        'musica acai versao 1',
      );
      expect(normalizeComparisonText('   ---   ')).toBe('');
    });
  });

  describe('formatMinutesSeconds', () => {
    it('formats waveform-style times flooring fractions and handling negatives/NaN', () => {
      expect(formatMinutesSeconds(0)).toBe('00:00');
      expect(formatMinutesSeconds(-5)).toBe('00:00');
      expect(formatMinutesSeconds(Number.NaN)).toBe('00:00');
      expect(formatMinutesSeconds(Number.POSITIVE_INFINITY)).toBe('00:00');
      expect(formatMinutesSeconds(65.9)).toBe('01:05');
      expect(formatMinutesSeconds(3661)).toBe('61:01');
    });

    it('formats track durations with rounding and --:-- placeholder for 0 or invalid', () => {
      const opts = {
        round: true,
        treatZeroAsInvalid: true,
        invalidLabel: '--:--',
      } as const;
      expect(formatMinutesSeconds(0, opts)).toBe('--:--');
      expect(formatMinutesSeconds(-1, opts)).toBe('--:--');
      expect(formatMinutesSeconds(Number.NaN, opts)).toBe('--:--');
      expect(formatMinutesSeconds(0.2, opts)).toBe('00:00');
      expect(formatMinutesSeconds(59.6, opts)).toBe('01:00');
      expect(formatMinutesSeconds(125.4, opts)).toBe('02:05');
    });

    it('supports unpadded minutes when padMinutes is false', () => {
      expect(formatMinutesSeconds(185, { padMinutes: false })).toBe('3:05');
    });
  });

  describe('resolveTrackThumbnailUrl', () => {
    it('prefers explicit thumbnailUrl over YouTube videoId fallback', () => {
      expect(
        resolveTrackThumbnailUrl('https://cdn.example/custom.jpg', 'abc12345678'),
      ).toBe('https://cdn.example/custom.jpg');
    });

    it('falls back to standard YouTube hqdefault thumbnail when only videoId is present', () => {
      expect(resolveTrackThumbnailUrl('', 'abc12345678')).toBe(
        'https://i.ytimg.com/vi/abc12345678/hqdefault.jpg',
      );
      expect(resolveTrackThumbnailUrl(null, null)).toBe('');
    });
  });
});
