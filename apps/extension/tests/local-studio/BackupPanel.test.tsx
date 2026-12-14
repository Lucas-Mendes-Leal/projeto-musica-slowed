// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type {
  AndroidBridgeGlobalScope,
  SlowCoreAndroidBridge,
} from '../../src/android/androidBridge';
import { BackupPanel } from '../../src/local-studio/components/BackupPanel';

describe('BackupPanel.tsx (Pendência C · Etapa C3)', () => {
  afterEach(() => {
    cleanup();
    const scope = globalThis as unknown as AndroidBridgeGlobalScope;
    delete scope.__SLOWCORE_BACKUP_PREVIEW__;
  });

  it('exporta backup para Downloads enviando preferências do Estúdio e abre compartilhamento', () => {
    const exportBackupToDownloads = vi.fn((_studioPrefsJson: string) =>
      JSON.stringify({
        ok: true,
        fileName: 'slowcore-backup-2026-12-14.json',
        sizeBytes: 12_698,
      }),
    );
    const shareBackupFile = vi.fn(() => true);
    const bridge: SlowCoreAndroidBridge = {
      exportBackupToDownloads,
      shareBackupFile,
      pickBackupFileForImport: vi.fn(() => true),
      applyPendingBackup: vi.fn(),
      clearPendingBackup: vi.fn(),
    };

    render(
      <BackupPanel
        bridge={bridge}
        studioPreferences={{
          loudnessNormEnabled: false,
          crossfade: { enabled: true, durationSeconds: 6 },
        }}
        onRestored={vi.fn()}
        onClose={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Salvar backup em Downloads' }));
    expect(exportBackupToDownloads).toHaveBeenCalledTimes(1);
    expect(JSON.parse(exportBackupToDownloads.mock.calls[0]![0])).toEqual({
      loudnessNormEnabled: false,
      crossfade: { enabled: true, durationSeconds: 6 },
    });
    expect(screen.getByRole('status').textContent).toContain('slowcore-backup-2026-12-14.json');
    expect(screen.getByRole('status').textContent).toContain('12,4 KB');

    fireEvent.click(screen.getByRole('button', { name: 'Compartilhar backup' }));
    expect(shareBackupFile).toHaveBeenCalledTimes(1);
  });

  it('recebe prévia via callback SAF e aplica Mesclar (recomendado)', () => {
    const pickBackupFileForImport = vi.fn(() => true);
    const applyPendingBackup = vi.fn(() =>
      JSON.stringify({
        ok: true,
        mode: 'merge',
        matchedLocalTracksCount: 3,
        playlistsRestored: 4,
        customPresetsRestored: 2,
        playHistoryRestored: 3,
        monthlyBucketsRestored: 5,
        lyricsRestored: 2,
        savedRadiosRestored: 1,
        studioPreferences: {
          loudnessNormEnabled: false,
          crossfade: { enabled: true, durationSeconds: 5 },
        },
      }),
    );
    const onRestored = vi.fn();

    render(
      <BackupPanel
        bridge={{
          exportBackupToDownloads: vi.fn(),
          pickBackupFileForImport,
          applyPendingBackup,
          clearPendingBackup: vi.fn(),
        }}
        onRestored={onRestored}
        onClose={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: /Restaurar de arquivo/i }));
    expect(pickBackupFileForImport).toHaveBeenCalledTimes(1);

    const scope = globalThis as unknown as AndroidBridgeGlobalScope;
    act(() => {
      scope.__SLOWCORE_BACKUP_PREVIEW__?.(
        JSON.stringify({
          ok: true,
          format: 'slowcore-studio-backup',
          schemaVersion: 1,
          exportedAtMs: 1_797_000_000_000,
          appVersion: '0.19.0',
          playlistsCount: 4,
          customPresetsCount: 2,
          playHistoryCount: 3,
          monthlyBucketsCount: 5,
          lyricsCount: 2,
          savedRadiosCount: 1,
          catalogTracksCount: 4,
          matchedLocalTracksCount: 3,
          hasStudioPreferences: true,
          hasLyricsSettings: true,
        }),
      );
    });

    expect(screen.getByRole('heading', { name: 'Prévia do backup' })).toBeTruthy();
    expect(screen.getByText('3 de 4')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Mesclar (recomendado)' }));
    expect(applyPendingBackup).toHaveBeenCalledWith('merge');
    expect(onRestored).toHaveBeenCalledTimes(1);
    expect(onRestored.mock.calls[0]![0]).toMatchObject({
      ok: true,
      mode: 'merge',
      playlistsRestored: 4,
      studioPreferences: {
        loudnessNormEnabled: false,
        crossfade: { enabled: true, durationSeconds: 5 },
      },
    });
  });

  it('exige confirmação antes de Substituir tudo e limpa prévia ao Cancelar', () => {
    const applyPendingBackup = vi.fn(() =>
      JSON.stringify({
        ok: true,
        mode: 'replace',
        playlistsRestored: 2,
        customPresetsRestored: 1,
      }),
    );
    const clearPendingBackup = vi.fn(() => true);
    const onRestored = vi.fn();

    render(
      <BackupPanel
        bridge={{
          exportBackupToDownloads: vi.fn(),
          pickBackupFileForImport: vi.fn(() => true),
          applyPendingBackup,
          clearPendingBackup,
        }}
        onRestored={onRestored}
        onClose={vi.fn()}
      />,
    );

    const scope = globalThis as unknown as AndroidBridgeGlobalScope;
    const validPreview = JSON.stringify({
      ok: true,
      format: 'slowcore-studio-backup',
      schemaVersion: 1,
      playlistsCount: 2,
      customPresetsCount: 1,
      catalogTracksCount: 1,
      matchedLocalTracksCount: 1,
    });

    act(() => {
      scope.__SLOWCORE_BACKUP_PREVIEW__?.(validPreview);
    });

    // Primeiro clique em Substituir tudo apenas pede confirmação
    fireEvent.click(screen.getByRole('button', { name: 'Substituir tudo' }));
    expect(applyPendingBackup).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('button', { name: 'Confirmar substituição' }));
    expect(applyPendingBackup).toHaveBeenCalledWith('replace');
    expect(onRestored).toHaveBeenCalledTimes(1);

    // Nova prévia -> Cancelar limpa a prévia pendente
    act(() => {
      scope.__SLOWCORE_BACKUP_PREVIEW__?.(validPreview);
    });
    fireEvent.click(screen.getByRole('button', { name: 'Cancelar' }));
    expect(clearPendingBackup).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole('heading', { name: 'Prévia do backup' })).toBeNull();
  });

  it('exibe erro em português quando o backup selecionado é inválido sem liberar restauração', () => {
    render(
      <BackupPanel
        bridge={{
          exportBackupToDownloads: vi.fn(),
          pickBackupFileForImport: vi.fn(() => true),
          applyPendingBackup: vi.fn(),
        }}
        onRestored={vi.fn()}
        onClose={vi.fn()}
      />,
    );

    const scope = globalThis as unknown as AndroidBridgeGlobalScope;
    act(() => {
      scope.__SLOWCORE_BACKUP_PREVIEW__?.(
        JSON.stringify({
          ok: false,
          error: 'Este arquivo não é um backup válido do SlowCore Studio.',
        }),
      );
    });

    expect(screen.getByRole('alert').textContent).toContain(
      'Este arquivo não é um backup válido do SlowCore Studio.',
    );
    expect(screen.queryByRole('button', { name: 'Mesclar (recomendado)' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Substituir tudo' })).toBeNull();
  });
});
