import { Download, FolderOpen, Share2, ShieldCheck, X } from 'lucide-react';
import { useCallback, useEffect, useRef, useState, type ChangeEvent } from 'react';
import {
  parseBackupExportResponseJson,
  parseBackupPreviewJson,
  parseBackupRestoreResultJson,
  type AndroidBridgeGlobalScope,
  type BackupPreview,
  type BackupRestoreResult,
  type BackupStudioPreferences,
  type SlowCoreAndroidBridge,
} from '../../android/androidBridge';

export interface BackupPanelProps {
  readonly bridge: SlowCoreAndroidBridge;
  readonly studioPreferences?: BackupStudioPreferences;
  readonly onRestored: (result: BackupRestoreResult) => void;
  readonly onClose: () => void;
}

const DEFAULT_STUDIO_PREFERENCES: BackupStudioPreferences = {
  loudnessNormEnabled: true,
  crossfade: { enabled: false, durationSeconds: 4 },
};

function formatByteSize(bytes: number | undefined): string {
  if (!bytes || bytes <= 0) return '';
  if (bytes < 1024) return `${bytes} B`;
  const kb = bytes / 1024;
  return kb >= 100 ? `${Math.round(kb)} KB` : `${kb.toFixed(1).replace('.', ',')} KB`;
}

/**
 * Painel lazy "Backup e restauração" (Pendência C · Etapa C3):
 * exporta e restaura playlists, presets salvos, histórico/retrospectiva,
 * letras offline, rádios e preferências locais em um único arquivo `.json`.
 */
export function BackupPanel({
  bridge,
  studioPreferences = DEFAULT_STUDIO_PREFERENCES,
  onRestored,
  onClose,
}: BackupPanelProps) {
  const [busy, setBusy] = useState(false);
  const [statusMsg, setStatusMsg] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [preview, setPreview] = useState<BackupPreview | null>(null);
  const [confirmReplace, setConfirmReplace] = useState(false);

  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const previewRef = useRef<BackupPreview | null>(null);
  previewRef.current = preview;
  const previewHandlerRef = useRef<((raw: string | null) => void) | null>(null);

  const handleIncomingPreviewJson = useCallback((rawJson: string | null) => {
    setBusy(false);
    setConfirmReplace(false);
    if (rawJson === null) {
      setPreview(null);
      return;
    }
    const parsed = parseBackupPreviewJson(rawJson);
    if (!parsed.ok) {
      setPreview(null);
      setStatusMsg(null);
      setErrorMsg(parsed.error ?? 'Arquivo de backup inválido.');
      return;
    }
    setErrorMsg(null);
    setStatusMsg(null);
    setPreview(parsed);
  }, []);

  useEffect(() => {
    const scope = globalThis as unknown as AndroidBridgeGlobalScope;
    const handler = (rawJson: string | null) => {
      handleIncomingPreviewJson(rawJson);
    };
    previewHandlerRef.current = handler;
    scope.__SLOWCORE_BACKUP_PREVIEW__ = handler;

    return () => {
      if (scope.__SLOWCORE_BACKUP_PREVIEW__ === previewHandlerRef.current) {
        delete scope.__SLOWCORE_BACKUP_PREVIEW__;
      }
      if (previewRef.current) {
        bridge.clearPendingBackup?.();
      }
    };
  }, [bridge, handleIncomingPreviewJson]);

  function handleExportDownloads(): void {
    setErrorMsg(null);
    setStatusMsg(null);
    const prefsJson = JSON.stringify(studioPreferences);
    const res = parseBackupExportResponseJson(bridge.exportBackupToDownloads?.(prefsJson));
    if (!res.ok) {
      setErrorMsg(res.error ?? 'Não foi possível salvar o backup em Downloads.');
      return;
    }
    const sizeLabel = formatByteSize(res.sizeBytes);
    const detail = [res.fileName, sizeLabel ? `(${sizeLabel})` : ''].filter(Boolean).join(' ');
    setStatusMsg(
      detail ? `Backup salvo em Downloads: ${detail}.` : 'Backup salvo em Downloads.',
    );
  }

  function handleShareBackup(): void {
    setErrorMsg(null);
    setStatusMsg(null);
    const prefsJson = JSON.stringify(studioPreferences);
    const shared = Boolean(bridge.shareBackupFile?.(prefsJson));
    if (!shared) {
      setErrorMsg('Não foi possível abrir o compartilhamento do backup.');
      return;
    }
    setStatusMsg('Escolha onde enviar ou guardar seu arquivo de backup.');
  }

  function handleTriggerPick(): void {
    setErrorMsg(null);
    setStatusMsg(null);
    setConfirmReplace(false);
    if (bridge.pickBackupFileForImport) {
      setBusy(true);
      const started = bridge.pickBackupFileForImport();
      if (!started) {
        setBusy(false);
        setErrorMsg('Não foi possível abrir o seletor de arquivos do aparelho.');
      }
      return;
    }
    fileInputRef.current?.click();
  }

  async function handleFallbackFileSelected(event: ChangeEvent<HTMLInputElement>): Promise<void> {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    setBusy(true);
    try {
      const text = await file.text();
      if (!bridge.inspectBackupJsonText) {
        setBusy(false);
        setErrorMsg('Inspeção de backup indisponível neste ambiente.');
        return;
      }
      handleIncomingPreviewJson(bridge.inspectBackupJsonText(text));
    } catch {
      setBusy(false);
      setErrorMsg('Não foi possível ler o arquivo escolhido.');
    }
  }

  function handleApplyRestore(mode: 'merge' | 'replace'): void {
    setErrorMsg(null);
    setStatusMsg(null);
    if (!bridge.applyPendingBackup) {
      setErrorMsg('Restauração indisponível neste ambiente.');
      return;
    }
    const result = parseBackupRestoreResultJson(bridge.applyPendingBackup(mode), mode);
    if (!result.ok) {
      setErrorMsg(result.error ?? 'Não foi possível restaurar o backup.');
      return;
    }
    setPreview(null);
    setConfirmReplace(false);
    setStatusMsg(
      mode === 'replace'
        ? `Backup restaurado por substituição (${result.playlistsRestored} playlists e ${result.customPresetsRestored} presets).`
        : `Backup mesclado com sucesso (${result.playlistsRestored} playlists e ${result.customPresetsRestored} presets).`,
    );
    onRestored(result);
  }

  function handleCancelPreview(): void {
    bridge.clearPendingBackup?.();
    setPreview(null);
    setConfirmReplace(false);
    setErrorMsg(null);
  }

  return (
    <section
      aria-label="Backup e restauração"
      className="space-y-4 rounded-2xl border border-violet-500/40 bg-studio-card p-4 sm:p-5"
    >
      <div className="flex items-start justify-between gap-3">
        <div className="space-y-1">
          <div className="flex items-center gap-2">
            <ShieldCheck className="h-4 w-4 text-emerald-300" aria-hidden="true" />
            <h2 className="text-sm font-semibold text-gray-100">Backup e restauração local</h2>
          </div>
          <p className="text-xs text-gray-400">
            Salva playlists, presets personalizados, letras offline, histórico, rádios e
            preferências em um arquivo <code>.json</code> leve (sem senhas, cookies ou arquivos de
            áudio).
          </p>
        </div>

        <button
          type="button"
          onClick={onClose}
          aria-label="Fechar painel de backup"
          className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-xl border border-studio-border bg-studio-bg text-gray-300 hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
        >
          <X className="h-4 w-4" aria-hidden="true" />
        </button>
      </div>

      <div className="flex flex-wrap gap-2">
        {bridge.exportBackupToDownloads && (
          <button
            type="button"
            disabled={busy}
            onClick={handleExportDownloads}
            className="inline-flex min-h-[44px] items-center gap-2 rounded-xl bg-violet-600 px-3.5 text-sm font-semibold text-white transition hover:bg-violet-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-45"
          >
            <Download className="h-4 w-4" aria-hidden="true" />
            <span>Salvar backup em Downloads</span>
          </button>
        )}

        {bridge.shareBackupFile && (
          <button
            type="button"
            disabled={busy}
            onClick={handleShareBackup}
            className="inline-flex min-h-[44px] items-center gap-2 rounded-xl border border-studio-border bg-studio-bg px-3.5 text-sm font-medium text-gray-100 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-45"
          >
            <Share2 className="h-4 w-4 text-cyan-300" aria-hidden="true" />
            <span>Compartilhar backup</span>
          </button>
        )}

        {(bridge.pickBackupFileForImport || bridge.inspectBackupJsonText) && (
          <button
            type="button"
            disabled={busy}
            onClick={handleTriggerPick}
            className="inline-flex min-h-[44px] items-center gap-2 rounded-xl border border-studio-border bg-studio-bg px-3.5 text-sm font-medium text-gray-100 transition hover:border-emerald-400/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400 disabled:opacity-45"
          >
            <FolderOpen className="h-4 w-4 text-emerald-300" aria-hidden="true" />
            <span>{busy ? 'Lendo backup...' : 'Restaurar de arquivo (.json)'}</span>
          </button>
        )}

        <input
          ref={fileInputRef}
          type="file"
          accept=".json,application/json"
          aria-label="Selecionar arquivo de backup JSON"
          onChange={(e) => void handleFallbackFileSelected(e)}
          className="hidden"
        />
      </div>

      {statusMsg && (
        <p
          role="status"
          className="rounded-xl border border-emerald-500/40 bg-emerald-500/10 px-3 py-2 text-xs text-emerald-200"
        >
          {statusMsg}
        </p>
      )}

      {errorMsg && (
        <p
          role="alert"
          className="rounded-xl border border-red-500/40 bg-red-500/10 px-3 py-2 text-xs text-red-200"
        >
          {errorMsg}
        </p>
      )}

      {preview && preview.ok && (
        <div
          aria-label="Prévia do backup"
          className="space-y-3 rounded-xl border border-studio-border bg-studio-bg/90 p-3.5"
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3 className="text-xs font-semibold uppercase tracking-wider text-violet-200">
              Prévia do backup
            </h3>
            {preview.appVersion && (
              <span className="text-[11px] text-gray-400">Versão {preview.appVersion}</span>
            )}
          </div>

          <dl className="grid grid-cols-2 gap-2 text-xs sm:grid-cols-3">
            <div className="rounded-lg border border-studio-border/60 bg-studio-card/70 px-2.5 py-2">
              <dt className="text-[11px] text-gray-400">Playlists</dt>
              <dd className="font-semibold text-gray-100">{preview.playlistsCount}</dd>
            </div>
            <div className="rounded-lg border border-studio-border/60 bg-studio-card/70 px-2.5 py-2">
              <dt className="text-[11px] text-gray-400">Presets salvos</dt>
              <dd className="font-semibold text-gray-100">{preview.customPresetsCount}</dd>
            </div>
            <div className="rounded-lg border border-studio-border/60 bg-studio-card/70 px-2.5 py-2">
              <dt className="text-[11px] text-gray-400">Letras offline</dt>
              <dd className="font-semibold text-gray-100">{preview.lyricsCount}</dd>
            </div>
            <div className="rounded-lg border border-studio-border/60 bg-studio-card/70 px-2.5 py-2">
              <dt className="text-[11px] text-gray-400">Rádios guardadas</dt>
              <dd className="font-semibold text-gray-100">{preview.savedRadiosCount}</dd>
            </div>
            <div className="rounded-lg border border-studio-border/60 bg-studio-card/70 px-2.5 py-2">
              <dt className="text-[11px] text-gray-400">Histórico / Mês</dt>
              <dd className="font-semibold text-gray-100">
                {preview.playHistoryCount} / {preview.monthlyBucketsCount}
              </dd>
            </div>
            <div className="rounded-lg border border-studio-border/60 bg-studio-card/70 px-2.5 py-2">
              <dt className="text-[11px] text-gray-400">Músicas ligadas aqui</dt>
              <dd className="font-semibold text-emerald-200">
                {preview.matchedLocalTracksCount} de {preview.catalogTracksCount}
              </dd>
            </div>
          </dl>

          <p className="text-[11px] text-gray-400">
            Seus arquivos de áudio já baixados no celular continuam intactos nos dois modos.
          </p>

          <div className="flex flex-wrap items-center gap-2">
            {!confirmReplace ? (
              <>
                <button
                  type="button"
                  onClick={() => handleApplyRestore('merge')}
                  className="inline-flex min-h-[44px] items-center rounded-xl bg-emerald-600 px-3.5 text-xs font-semibold text-white transition hover:bg-emerald-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400"
                >
                  Mesclar (recomendado)
                </button>
                <button
                  type="button"
                  onClick={() => setConfirmReplace(true)}
                  className="inline-flex min-h-[44px] items-center rounded-xl border border-amber-500/50 bg-amber-500/10 px-3.5 text-xs font-semibold text-amber-200 transition hover:bg-amber-500/20 focus:outline-none focus-visible:ring-2 focus-visible:ring-amber-400"
                >
                  Substituir tudo
                </button>
                <button
                  type="button"
                  onClick={handleCancelPreview}
                  className="inline-flex min-h-[44px] items-center rounded-xl border border-studio-border bg-studio-card px-3.5 text-xs font-medium text-gray-300 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                >
                  Cancelar
                </button>
              </>
            ) : (
              <>
                <span className="text-xs font-medium text-amber-200">
                  Substituir playlists, presets, letras e histórico pelos do backup?
                </span>
                <button
                  type="button"
                  onClick={() => handleApplyRestore('replace')}
                  className="inline-flex min-h-[44px] items-center rounded-xl bg-amber-600 px-3.5 text-xs font-semibold text-white transition hover:bg-amber-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-amber-400"
                >
                  Confirmar substituição
                </button>
                <button
                  type="button"
                  onClick={() => setConfirmReplace(false)}
                  className="inline-flex min-h-[44px] items-center rounded-xl border border-studio-border bg-studio-card px-3.5 text-xs font-medium text-gray-300 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400"
                >
                  Voltar
                </button>
              </>
            )}
          </div>
        </div>
      )}
    </section>
  );
}
