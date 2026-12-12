import { useEffect, useState } from 'react';
import {
  areAudioSettingsEqual,
  clampAudioSettings,
  type AmbiencePresetId,
  type AudioSettings,
  type CustomPreset,
  type CustomPresetFamily,
  type OfficialPresetId,
  stripAmbienceTags,
} from '@slowcore/audio-presets';
import {
  mixBaseForCustom,
  toggleAmbienceForCurrent,
  selectPresetKeepingAmbience,
} from '../shared/presetSelection';
import { ShieldCheck } from 'lucide-react';
import type {
  BackgroundMessage,
  ExtensionStorageState,
  TabMediaStatus,
} from '../shared/messages';
import { EMPTY_LOOP_STATE, type LoopPoint, type LoopState } from '../shared/loopRange';
import {
  chromePopupBridge,
  isErrorResponse,
  isStateAndTabResponse,
  isStateOnlyResponse,
  type PopupBridge,
} from './api';
import { CustomPresetsSection } from './components/CustomPresetsSection';
import { LIMITED_EFFECTS_NOTICE } from '../shared/siteSupport';
import { LoopControls } from './components/LoopControls';
import { ManualControls } from './components/ManualControls';
import { OptionalSitesSection } from './components/OptionalSitesSection';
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
  const [grantedOrigins, setGrantedOrigins] = useState<string[]>([]);
  const [manualExpanded, setManualExpanded] = useState(false);
  const [editingPresetId, setEditingPresetId] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;

    async function loadInitial() {
      try {
        const [res, origins] = await Promise.all([
          bridge.send({ type: 'GET_STATE' }),
          bridge.getGrantedOptionalOrigins
            ? bridge.getGrantedOptionalOrigins().catch(() => [])
            : Promise.resolve([]),
        ]);
        if (cancelled) return;
        setGrantedOrigins(origins);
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
      <div
        role="status"
        aria-live="polite"
        className="flex min-h-[260px] w-[380px] items-center justify-center bg-studio-bg p-6 text-xs text-gray-400"
      >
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

  const editingPreset =
    editingPresetId !== null
      ? storageState.customPresets.find((p) => p.id === editingPresetId) ?? null
      : null;

  const activeCustomPreset = (() => {
    if (!currentSettings.enabled || currentSettings.presetId !== 'custom') {
      return null;
    }
    const preferredId = editingPresetId ?? storageState.activeCustomPresetId;
    if (typeof preferredId === 'string' && preferredId.length > 0) {
      return storageState.customPresets.find((p) => p.id === preferredId) ?? null;
    }
    if (storageState.activeCustomPresetId === undefined && editingPresetId === null) {
      return (
        storageState.customPresets.find((p) =>
          areAudioSettingsEqual(p.settings, currentSettings),
        ) ?? null
      );
    }
    return null;
  })();

  // Etapa 7.7: personalizado salvo de Slowed/Nightcore ativo recebe ambiente
  const customMixBase = mixBaseForCustom(currentSettings, activeCustomPreset);

  function applyOptimisticSettings(
    nextSettings: AudioSettings,
    nextActiveCustomPresetId: string | null = null,
  ): void {
    setStorageState((prev) =>
      prev
        ? {
            ...prev,
            activeSettings: nextSettings,
            activeCustomPresetId:
              nextSettings.presetId === 'custom' ? nextActiveCustomPresetId : null,
          }
        : prev,
    );
    setTabStatus((prev) =>
      prev && prev.supported
        ? { ...prev, settings: nextSettings, rememberedForVideo: false }
        : prev,
    );
  }

  function handleSelectPreset(presetId: OfficialPresetId): void {
    setEditingPresetId(null);
    // Fase 6: trocar de velocidade (Slowed → Nightcore) mantém o ambiente misturado.
    const nextSettings = selectPresetKeepingAmbience(currentSettings, presetId);
    applyOptimisticSettings(nextSettings, null);
    void dispatchAction({
      type: 'SET_GLOBAL_SETTINGS',
      settings: nextSettings,
      activeCustomPresetId: null,
    });
  }

  function handleSelectAmbience(ambienceId: AmbiencePresetId | null): void {
    // Fase 7: liga/desliga o ambiente (até 2 juntos); chip bloqueado não muda nada.
    const nextSettings = toggleAmbienceForCurrent(currentSettings, ambienceId, customMixBase);
    if (nextSettings === null) {
      return;
    }
    // Etapa 7.7: num personalizado, guarda de qual veio (para Nenhum voltar a ele)
    const keepCustomId = customMixBase !== null ? activeCustomPreset?.id ?? null : null;
    setEditingPresetId(null);
    applyOptimisticSettings(nextSettings, keepCustomId);
    void dispatchAction({
      type: 'SET_GLOBAL_SETTINGS',
      settings: nextSettings,
      activeCustomPresetId: keepCustomId,
    });
  }

  function handleSelectCustom(): void {
    setEditingPresetId(null);
    setManualExpanded(true);
    const nextSettings = clampAudioSettings({
      ...currentSettings,
      presetId: 'custom',
      enabled: true,
    });
    applyOptimisticSettings(nextSettings, null);
    void dispatchAction({
      type: 'SET_GLOBAL_SETTINGS',
      settings: nextSettings,
      activeCustomPresetId: null,
    });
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
    const nextCustomId = editingPresetId ?? null;
    applyOptimisticSettings(nextSettings, nextCustomId);
    void dispatchAction({
      type: 'SET_GLOBAL_SETTINGS',
      settings: nextSettings,
      activeCustomPresetId: nextCustomId,
    });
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
        ...(tabStatus.loop ? { loop: tabStatus.loop } : {}),
      });
    }
  }

  // Fase 10: "Repetir música" / "Repetir trecho" na aba do vídeo
  function handleLoopChange(loop: LoopState): void {
    setTabStatus((prev) => (prev ? { ...prev, loop } : prev));
    void dispatchAction({ type: 'SET_TAB_LOOP', loop });
  }

  function handleMarkLoopPoint(point: LoopPoint): void {
    void dispatchAction({ type: 'MARK_TAB_LOOP_POINT', point });
  }

  async function handleSaveCustomPreset(
    name: string,
    family: CustomPresetFamily,
    existingId?: string,
  ): Promise<boolean> {
    const existing = existingId
      ? storageState?.customPresets.find((p) => p.id === existingId)
      : undefined;
    const savedSettings = clampAudioSettings(
      stripAmbienceTags({ ...currentSettings, presetId: 'custom', enabled: true }),
    );
    const preset: CustomPreset = {
      id: existing?.id ?? createPresetId(),
      name,
      family,
      createdAt: existing?.createdAt ?? new Date().toISOString(),
      settings: savedSettings,
    };
    const ok = await dispatchAction({ type: 'SAVE_CUSTOM_PRESET', preset });
    if (ok) {
      setEditingPresetId(null);
      applyOptimisticSettings(savedSettings, preset.id);
      await dispatchAction({
        type: 'SET_GLOBAL_SETTINGS',
        settings: savedSettings,
        activeCustomPresetId: preset.id,
      });
    }
    return ok;
  }

  function handleApplyCustomPreset(preset: CustomPreset): void {
    setEditingPresetId(null);
    const nextSettings = clampAudioSettings({
      ...preset.settings,
      presetId: 'custom',
      enabled: true,
    });
    applyOptimisticSettings(nextSettings, preset.id);
    void dispatchAction({
      type: 'SET_GLOBAL_SETTINGS',
      settings: nextSettings,
      activeCustomPresetId: preset.id,
    });
  }

  function handleStartEditCustomPreset(preset: CustomPreset): void {
    setEditingPresetId(preset.id);
    setManualExpanded(true);
    const nextSettings = clampAudioSettings({
      ...preset.settings,
      presetId: 'custom',
      enabled: true,
    });
    applyOptimisticSettings(nextSettings, preset.id);
    void dispatchAction({
      type: 'SET_GLOBAL_SETTINGS',
      settings: nextSettings,
      activeCustomPresetId: preset.id,
    });
  }

  function handleDeleteCustomPreset(id: string): void {
    if (editingPresetId === id) {
      setEditingPresetId(null);
    }
    void dispatchAction({ type: 'DELETE_CUSTOM_PRESET', id });
  }

  async function refreshGrantedOrigins(): Promise<void> {
    if (!bridge.getGrantedOptionalOrigins) {
      return;
    }
    const next = await bridge.getGrantedOptionalOrigins().catch(() => []);
    setGrantedOrigins(next);
  }

  async function handleEnableOptionalSite(
    origins: readonly string[],
    label: string,
  ): Promise<void> {
    if (!bridge.requestSitePermission) {
      setErrorMessage(`Solicitação de permissão indisponível para ${label}.`);
      return;
    }
    setBusy(true);
    setErrorMessage(null);
    try {
      const granted = await bridge.requestSitePermission(origins);
      if (!granted) {
        setErrorMessage(`Permissão para ${label} não concedida no navegador.`);
        return;
      }
      await dispatchAction({ type: 'ACTIVATE_OPTIONAL_SITE', origins });
      await refreshGrantedOrigins();
    } catch {
      setErrorMessage(`Não foi possível ativar o suporte em ${label}.`);
    } finally {
      setBusy(false);
    }
  }

  async function handleDisableOptionalSite(
    origins: readonly string[],
    label: string,
  ): Promise<void> {
    if (!bridge.removeSitePermission) {
      return;
    }
    setBusy(true);
    setErrorMessage(null);
    try {
      await bridge.removeSitePermission(origins);
      await dispatchAction({ type: 'SYNC_OPTIONAL_SITES' });
      await refreshGrantedOrigins();
    } catch {
      setErrorMessage(`Não foi possível remover a permissão de ${label}.`);
    } finally {
      setBusy(false);
    }
  }

  async function handleStartTabCapture(): Promise<void> {
    if (!bridge.requestTabCapture) {
      setErrorMessage(
        'Modo Compatibilidade indisponível neste navegador. Use Chrome ou Edge no computador.',
      );
      return;
    }
    setBusy(true);
    setErrorMessage(null);
    try {
      const { tabId, streamId } = await bridge.requestTabCapture();
      const res = await bridge.send({
        type: 'START_TAB_CAPTURE',
        tabId,
        streamId,
      });
      if (isErrorResponse(res)) {
        setErrorMessage(res.error);
      } else if (isStateAndTabResponse(res)) {
        setStorageState(res.state);
        setTabStatus(res.tabStatus);
      }
    } catch (error) {
      setErrorMessage(
        error instanceof Error
          ? error.message
          : 'Não foi possível iniciar a captura de áudio desta aba.',
      );
    } finally {
      setBusy(false);
    }
  }

  async function handleStopTabCapture(): Promise<void> {
    await dispatchAction({ type: 'STOP_TAB_CAPTURE' });
  }

  return (
    <div className="w-[380px] bg-studio-bg text-gray-100">
      <PopupHeader
        tabStatus={tabStatus}
        settings={currentSettings}
        busy={busy}
        onTogglePower={handleTogglePower}
        onOpenLocalFile={() => {
          bridge.openLocalStudio?.();
        }}
      />

      <main className="space-y-3.5 p-4">

        {errorMessage && (
          <div
            role="alert"
            className="rounded-xl border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-200"
          >
            {errorMessage}
          </div>
        )}

        {tabStatus.supported && tabStatus.platform === 'tab-capture' && (
          <div className="space-y-2 rounded-xl border border-amber-500/40 bg-amber-500/10 px-3 py-2.5 text-xs text-amber-100">
            <div className="flex items-center justify-between gap-2">
              <span className="font-semibold text-amber-200">
                Modo Compatibilidade ativo (Beta)
              </span>
              <button
                type="button"
                disabled={busy}
                onClick={() => void handleStopTabCapture()}
                className="shrink-0 rounded-lg border border-amber-400/40 bg-studio-bg px-2.5 py-1 text-[11px] font-semibold text-amber-100 transition hover:bg-amber-500/20 focus:outline-none focus-visible:ring-2 focus-visible:ring-amber-400 disabled:opacity-50"
              >
                Encerrar captura
              </button>
            </div>
            <p className="text-[11px] leading-relaxed text-amber-100/90">
              {tabStatus.tabCapture?.trackedMediaCount
                ? tabStatus.tabCapture.speedControlActive
                  ? `Reverb/EQ ativos na aba e velocidade sincronizada (${tabStatus.tabCapture.trackedMediaCount} player detectado).`
                  : `Reverb/EQ ativos na aba (${tabStatus.tabCapture.trackedMediaCount} player detectado; velocidade original).`
                : 'Reverb e EQ ativos na aba. Dê play ou troque de faixa se a velocidade ainda não tiver aplicado.'}
            </p>
          </div>
        )}

        {!tabStatus.supported && (
          tabStatus.drmRestricted ? (
            <div className="space-y-2 rounded-xl border border-amber-500/40 bg-amber-500/10 px-3 py-2.5 text-xs text-amber-100">
              <div className="font-semibold text-amber-200">
                {tabStatus.drmRestricted.serviceName} protegido por DRM
              </div>
              <p className="text-[11px] leading-relaxed text-amber-100/90">
                {tabStatus.drmRestricted.reason} Para preservar a segurança e evitar
                quebra de DRM, use a aba <strong>Arquivo local</strong> para seus arquivos
                ou players suportados (YouTube, SoundCloud e Bandcamp).
              </p>
              {tabStatus.tabCapture?.available ? (
                <div className="space-y-1.5 pt-0.5">
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => void handleStartTabCapture()}
                    className="w-full rounded-lg bg-amber-600 px-3 py-1.5 text-xs font-semibold text-white transition hover:bg-amber-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-amber-400 disabled:opacity-50"
                  >
                    Ativar Modo Compatibilidade (Beta)
                  </button>
                  <p className="text-[10px] leading-relaxed text-amber-100/80">
                    Captura o áudio da aba para Reverb/EQ e tenta ajustar velocidade e
                    tom no player, sem quebrar DRM (Chrome/Edge PC; exibe ícone de aba
                    capturada).
                  </p>
                </div>
              ) : (
                <p className="text-[10px] text-amber-100/75">
                  O Modo Compatibilidade por captura de aba está disponível apenas no
                  Chrome ou Edge no computador.
                </p>
              )}
            </div>
          ) : tabStatus.optionalSite && !tabStatus.optionalSite.granted ? (
            <div className="space-y-2 rounded-xl border border-cyan-500/40 bg-cyan-500/10 px-3 py-2.5 text-xs text-cyan-100">
              <p className="text-[11px] leading-relaxed">
                O acesso a <strong>{tabStatus.optionalSite.label}</strong> é opcional e só
                é ligado se você autorizar este site.
              </p>
              <button
                type="button"
                disabled={busy}
                onClick={() => {
                  const target = tabStatus.optionalSite;
                  if (target) {
                    void handleEnableOptionalSite(target.origins, target.label);
                  }
                }}
                className="w-full rounded-lg bg-cyan-600 px-3 py-1.5 text-xs font-semibold text-white transition hover:bg-cyan-500 focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400 disabled:opacity-50"
              >
                Ativar SlowCore em {tabStatus.optionalSite.label}
              </button>
            </div>
          ) : tabStatus.optionalSite && tabStatus.optionalSite.granted ? (
            <div className="space-y-2 rounded-xl border border-studio-border bg-studio-card px-3 py-2.5 text-xs text-gray-300">
              <p>
                Permissão ativa em <strong>{tabStatus.optionalSite.label}</strong>. Inicie o
                play em um áudio ou vídeo HTML5 na página para aplicar o efeito ao vivo.
              </p>
              {tabStatus.tabCapture?.available && (
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => void handleStartTabCapture()}
                  className="w-full rounded-lg border border-cyan-500/40 bg-cyan-500/10 px-2.5 py-1.5 text-[11px] font-semibold text-cyan-100 transition hover:bg-cyan-500/20 focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400 disabled:opacity-50"
                >
                  Usar Modo Compatibilidade (Captura de Aba)
                </button>
              )}
            </div>
          ) : (
            <div className="rounded-xl border border-studio-border bg-studio-card px-3 py-2.5 text-xs text-gray-300">
              Abra o <strong>YouTube</strong>, <strong>YouTube Music</strong>,{' '}
              <strong>SoundCloud</strong>, <strong>Bandcamp</strong> ou um player HTML5
              para ouvir ao vivo. Você já pode deixar um preset escolhido abaixo para a
              próxima música.
            </div>
          )
        )}

        <PresetGrid
          activeSettings={currentSettings}
          onSelectPreset={handleSelectPreset}
          onSelectCustom={handleSelectCustom}
          onSelectAmbience={handleSelectAmbience}
          isCustomPresetActive={Boolean(activeCustomPreset)}
          activeCustomPresetName={activeCustomPreset?.name ?? null}
          customMixBase={customMixBase}
        />

        {tabStatus.effectsLimited && (
          <div className="rounded-xl border border-amber-500/40 bg-amber-500/10 px-3 py-2.5 text-xs text-amber-100">
            {LIMITED_EFFECTS_NOTICE}
          </div>
        )}

        {tabStatus.supported && tabStatus.platform !== 'tab-capture' && (
          <LoopControls
            loop={tabStatus.loop ?? EMPTY_LOOP_STATE}
            duration={tabStatus.duration ?? null}
            disabled={!tabStatus.hasVideoElement}
            hint={
              tabStatus.hasVideoElement
                ? null
                : 'Dê play na música para poder repetir.'
            }
            onChange={handleLoopChange}
            onMarkPoint={handleMarkLoopPoint}
          />
        )}

        <CustomPresetsSection
          tabStatus={tabStatus}
          customPresets={storageState.customPresets}
          currentSettings={currentSettings}
          activeCustomPresetId={activeCustomPreset?.id ?? null}
          editingPreset={editingPreset}
          onToggleRemember={handleToggleRemember}
          onSaveCustomPreset={handleSaveCustomPreset}
          onApplyCustomPreset={handleApplyCustomPreset}
          onStartEditCustomPreset={handleStartEditCustomPreset}
          onCancelEditCustomPreset={() => setEditingPresetId(null)}
          onDeleteCustomPreset={handleDeleteCustomPreset}
        />

        <OptionalSitesSection
          grantedOrigins={grantedOrigins}
          busy={busy}
          onEnableSite={handleEnableOptionalSite}
          onDisableSite={handleDisableOptionalSite}
        />

        <ManualControls
          settings={currentSettings}
          onChange={handleManualChange}
          onReset={handleReset}
          expanded={manualExpanded}
          onExpandedChange={setManualExpanded}
        />
      </main>

      <footer className="flex flex-wrap items-center justify-between gap-2 border-t border-studio-border bg-studio-card/60 px-4 py-2 text-[11px] text-gray-400">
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
