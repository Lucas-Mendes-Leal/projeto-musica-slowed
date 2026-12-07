import { useEffect, useState } from 'react';
import {
  clampAudioSettings,
  getPresetById,
  type AudioSettings,
  type CustomPreset,
  type OfficialPresetId,
} from '@slowcore/audio-presets';
import { Info, ShieldCheck, X } from 'lucide-react';
import type {
  BackgroundMessage,
  ExtensionStorageState,
  TabMediaStatus,
} from '../shared/messages';
import {
  chromePopupBridge,
  isErrorResponse,
  isStateAndTabResponse,
  isStateOnlyResponse,
  type PopupBridge,
} from './api';
import { CustomPresetsSection } from './components/CustomPresetsSection';
import { ManualControls } from './components/ManualControls';
import { PopupHeader } from './components/PopupHeader';
import { PresetGrid } from './components/PresetGrid';

interface AppProps {
  readonly bridge?: PopupBridge;
}

function createPresetId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return `custom-${crypto.randomUUID()}`;
  }
  return `custom-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
}

export function App({ bridge = chromePopupBridge }: AppProps) {
  const [storageState, setStorageState] = useState<ExtensionStorageState | null>(
    null,
  );
  const [tabStatus, setTabStatus] = useState<TabMediaStatus | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [localInfoBanner, setLocalInfoBanner] = useState(false);

  useEffect(() => {
    let cancelled = false;

    async function loadInitial() {
      try {
        const res = await bridge.send({ type: 'GET_STATE' });
        if (cancelled) return;
        if (isErrorResponse(res)) {
          setErrorMessage(res.error);
        } else if (isStateAndTabResponse(res)) {
          setStorageState(res.state);
          setTabStatus(res.tabStatus);
        }
      } catch {
        if (!cancelled) {
          setErrorMessage('Não foi possível conectar ao serviço da extensão.');
        }
      } finally {
        if (!cancelled) {
          setLoading(false);
        }
      }
    }

    void loadInitial();
    return () => {
      cancelled = true;
    };
  }, [bridge]);

  async function dispatchAction(
    message: BackgroundMessage,
  ): Promise<boolean> {
    setBusy(true);
    setErrorMessage(null);
    try {
      const res = await bridge.send(message);
      if (isErrorResponse(res)) {
        setErrorMessage(res.error);
        return false;
      }
      if (isStateAndTabResponse(res)) {
        setStorageState(res.state);
        setTabStatus(res.tabStatus);
        return true;
      }
      if (isStateOnlyResponse(res)) {
        setStorageState(res.state);
        return true;
      }
      return true;
    } catch {
      setErrorMessage('Falha ao atualizar o efeito na aba atual.');
      return false;
    } finally {
      setBusy(false);
    }
  }

  if (loading) {
    return (
      <div className="flex min-h-[260px] w-[380px] items-center justify-center bg-studio-bg p-6 text-xs text-gray-400">
        Carregando controles do SlowCore Studio...
      </div>
    );
  }

  if (!storageState || !tabStatus) {
    return (
      <div className="w-[380px] bg-studio-bg p-4 text-xs text-gray-200">
        <div className="rounded-xl border border-rose-500/40 bg-rose-500/10 p-3 text-rose-200">
          {errorMessage ?? 'Não foi possível carregar o SlowCore Studio.'}
        </div>
      </div>
    );
  }

  const currentSettings: AudioSettings = tabStatus.supported
    ? tabStatus.settings
    : storageState.activeSettings;

  function applyOptimisticSettings(nextSettings: AudioSettings): void {
    setStorageState((prev) =>
      prev ? { ...prev, activeSettings: nextSettings } : prev,
    );
    setTabStatus((prev) =>
      prev && prev.supported
        ? { ...prev, settings: nextSettings, rememberedForVideo: false }
        : prev,
    );
  }

  function handleSelectPreset(presetId: OfficialPresetId): void {
    const nextSettings = getPresetById(presetId).settings;
    applyOptimisticSettings(nextSettings);
    void dispatchAction({ type: 'SET_GLOBAL_SETTINGS', settings: nextSettings });
  }

  function handleTogglePower(): void {
    void dispatchAction({ type: 'TOGGLE_ACTIVE_TAB' });
  }

  function handleManualChange(patch: Partial<AudioSettings>): void {
    const nextSettings = clampAudioSettings({
      ...currentSettings,
      ...patch,
      presetId: 'custom',
      enabled: true,
    });
    applyOptimisticSettings(nextSettings);
    void dispatchAction({ type: 'SET_GLOBAL_SETTINGS', settings: nextSettings });
  }

  function handleReset(): void {
    handleSelectPreset('normal');
  }

  function handleToggleRemember(): void {
    if (!tabStatus?.supported || !tabStatus.videoKey) {
      return;
    }
    if (tabStatus.rememberedForVideo) {
      void dispatchAction({
        type: 'FORGET_FOR_VIDEO',
        videoKey: tabStatus.videoKey,
      });
    } else {
      void dispatchAction({
        type: 'REMEMBER_FOR_VIDEO',
        videoKey: tabStatus.videoKey,
        settings: currentSettings,
        title: tabStatus.trackTitle ?? undefined,
      });
    }
  }

  async function handleSaveCustomPreset(name: string): Promise<boolean> {
    const preset: CustomPreset = {
      id: createPresetId(),
      name,
      createdAt: new Date().toISOString(),
      settings: clampAudioSettings({
        ...currentSettings,
        presetId: 'custom',
        enabled: true,
      }),
    };
    return dispatchAction({ type: 'SAVE_CUSTOM_PRESET', preset });
  }

  function handleApplyCustomPreset(preset: CustomPreset): void {
    const nextSettings = clampAudioSettings({
      ...preset.settings,
      presetId: 'custom',
      enabled: true,
    });
    applyOptimisticSettings(nextSettings);
    void dispatchAction({ type: 'SET_GLOBAL_SETTINGS', settings: nextSettings });
  }

  function handleDeleteCustomPreset(id: string): void {
    void dispatchAction({ type: 'DELETE_CUSTOM_PRESET', id });
  }

  return (
    <div className="w-[380px] bg-studio-bg text-gray-100">
      <PopupHeader
        tabStatus={tabStatus}
        settings={currentSettings}
        busy={busy}
        onTogglePower={handleTogglePower}
        onOpenLocalFile={() => setLocalInfoBanner(true)}
      />

      <main className="space-y-3.5 p-4">
        {localInfoBanner && (
          <div
            role="status"
            className="flex items-start justify-between gap-2 rounded-xl border border-cyan-500/40 bg-cyan-500/10 px-3 py-2 text-xs text-cyan-100"
          >
            <div className="flex items-start gap-2">
              <Info
                className="mt-0.5 h-3.5 w-3.5 shrink-0 text-cyan-300"
                aria-hidden="true"
              />
              <span>
                A aba <strong>Arquivo Local</strong> (MP3, WAV e FLAC com
                Auto-BPM) entra na próxima etapa (1.5).
              </span>
            </div>
            <button
              type="button"
              onClick={() => setLocalInfoBanner(false)}
              aria-label="Fechar aviso"
              className="rounded p-0.5 text-cyan-200 hover:bg-cyan-500/20"
            >
              <X className="h-3.5 w-3.5" aria-hidden="true" />
            </button>
          </div>
        )}

        {errorMessage && (
          <div
            role="alert"
            className="rounded-xl border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-200"
          >
            {errorMessage}
          </div>
        )}

        {!tabStatus.supported && (
          <div className="rounded-xl border border-studio-border bg-studio-card px-3 py-2.5 text-xs text-gray-300">
            Abra o <strong>YouTube</strong> ou <strong>YouTube Music</strong>{' '}
            para ouvir ao vivo. Você já pode deixar um preset escolhido abaixo
            para a próxima música.
          </div>
        )}

        <PresetGrid
          activeSettings={currentSettings}
          onSelectPreset={handleSelectPreset}
        />

        <CustomPresetsSection
          tabStatus={tabStatus}
          customPresets={storageState.customPresets}
          currentSettings={currentSettings}
          onToggleRemember={handleToggleRemember}
          onSaveCustomPreset={handleSaveCustomPreset}
          onApplyCustomPreset={handleApplyCustomPreset}
          onDeleteCustomPreset={handleDeleteCustomPreset}
        />

        <ManualControls
          settings={currentSettings}
          onChange={handleManualChange}
          onReset={handleReset}
        />
      </main>

      <footer className="flex items-center justify-between gap-2 border-t border-studio-border bg-studio-card/60 px-4 py-2 text-[11px] text-gray-400">
        <span className="inline-flex items-center gap-1">
          <ShieldCheck
            className="h-3.5 w-3.5 text-emerald-400"
            aria-hidden="true"
          />
          <span>Proteção contra estouro ligada</span>
        </span>
        <span>Alt+Shift+S · Alt+Shift+N</span>
      </footer>
    </div>
  );
}

export default App;
