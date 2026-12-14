import {
  AMBIENCE_PRESET_IDS,
  AUDIO_LIMITS,
  OFFICIAL_PRESETS,
  REVERB_ROOM_TYPES,
  getPresetById,
  type AmbiencePresetId,
  type AudioPresetDefinition,
  type AudioSettings,
  type CustomPreset,
  type OfficialPresetId,
  type ReverbRoomType,
} from '@slowcore/audio-presets';
import type { SupportedPlatform, TabMediaStatus } from '../shared/messages.js';
import {
  canMixAmbiences,
  currentAmbiences,
  getAmbienceChipState,
  mixBaseForCustom,
  mixLabelForCurrent,
} from '../shared/presetSelection.js';
import { formatPlatformDisplayName, LIMITED_EFFECTS_NOTICE } from '../shared/siteSupport.js';
import {
  EMPTY_LOOP_STATE,
  applyTypedLoopTime,
  formatSectionPoint,
  formatSectionSummary,
  type LoopPoint,
  type LoopState,
} from '../shared/loopRange.js';
import {
  EMPTY_SLEEP_TIMER_STATE,
  SLEEP_TIMER_PRESET_MINUTES,
  formatSleepTimerRemaining,
  liveSleepTimerRemainingMs,
  parseCustomSleepMinutes,
  type SleepTimerState,
} from '../local-studio/sleepTimer.js';
import { FLOATING_OVERLAY_CSS } from './floatingOverlayStyles.js';

export const FLOATING_OVERLAY_HOST_ID = 'slowcore-studio-floating-host';

export interface FloatingOverlayVisibilityInput {
  readonly platform: SupportedPlatform | null;
  readonly viewportWidth: number;
  readonly isCoarsePointer: boolean;
  readonly forceVisible?: boolean;
}

export interface FloatingOverlayCallbacks {
  onSelectPreset(presetId: OfficialPresetId): void;
  /** Fase 6: mistura um ambiente ao preset de velocidade ativo. Sem ele, a fileira não aparece. */
  onSelectAmbience?(ambienceId: AmbiencePresetId | null): void;
  onTogglePower(): void;
  onManualChange(patch: Partial<AudioSettings>): void;
  onReset(): void;
  onToggleRemember(): void;
  onOpenLocalStudio(): void;
  /** Aplica um preset salvo pelo usuario (bloco "Seus salvos"). Sem ele, o bloco nao aparece. */
  onApplyCustomPreset?(preset: CustomPreset): void;
  /** Pede ao host a lista atualizada de presets salvos (chamado ao abrir a gaveta). */
  onRequestCustomPresets?(): void;
  /** Baixa o audio do video atual para a Minha Playlist (disponivel no APK Android). */
  onDownloadToPlaylist?(videoUrl: string, trackTitle: string | null): void;
  /** Etapa 12.5: pede ao app para abrir a janela nativa "Adicionar a uma playlist". */
  onAddDownloadedToPlaylist?(videoUrl: string): void;
  /** Etapa 13.4 (Plano B): guarda a fila de rádio aberta no YouTube Music no aparelho. */
  onSaveRadioQueue?(): { readonly ok: boolean; readonly count: number; readonly message?: string };
  /** Fase 10: troca "Repetir música" / "Repetir trecho". Sem ele (e o de marcar), o bloco não aparece. */
  onLoopChange?(loop: LoopState): void;
  /** Fase 10: "Marcar início" / "Marcar fim" com o tempo atual do vídeo. */
  onMarkLoopPoint?(point: LoopPoint): void;
  /** Etapa 14.4: timer para dormir (usado no APK em YouTube / SoundCloud). */
  onStartSleepMinutes?(minutes: number): void;
  onStartSleepEndOfTrack?(): void;
  onCancelSleepTimer?(): void;
}

export interface FloatingOverlayCompatModeOption {
  readonly enabled: boolean;
  readonly onToggle: (next: boolean) => void;
}

export interface FloatingOverlayDownloadState {
  readonly status: 'idle' | 'busy' | 'done' | 'error';
  readonly label?: string;
}

export interface FloatingOverlayControllerOptions {
  readonly doc?: Document;
  readonly win?: Window;
  readonly callbacks: FloatingOverlayCallbacks;
  readonly initialTopPercent?: number;
  readonly compatMode?: FloatingOverlayCompatModeOption;
}

type CategoryFilter = 'all' | 'slowed' | 'nightcore' | 'atmospheric';
type DrawerTab = 'effects' | 'actions';

const DRAWER_TABS: readonly { readonly id: DrawerTab; readonly label: string }[] = [
  { id: 'effects', label: 'Efeitos' },
  { id: 'actions', label: 'Ações' },
];

const CATEGORY_TABS: readonly { readonly id: CategoryFilter; readonly label: string }[] = [
  { id: 'all', label: 'Todos' },
  { id: 'slowed', label: 'Slowed' },
  { id: 'nightcore', label: 'Acelerados' },
  { id: 'atmospheric', label: 'Ambiente' },
];

const SAVED_FILTER_TABS: readonly { readonly id: CategoryFilter; readonly label: string }[] = [
  { id: 'all', label: 'Todas' },
  { id: 'slowed', label: 'Slowed' },
  { id: 'nightcore', label: 'Acelerados' },
  { id: 'atmospheric', label: 'Ambiente' },
];

const ROOM_SHORT_LABELS: Record<ReverbRoomType, string> = {
  none: 'Sem eco',
  room: 'Quarto',
  hall: 'Salão',
  cathedral: 'Catedral',
  dream: 'Etéreo',
};

const ROOM_MANUAL_LABELS: Record<ReverbRoomType, string> = {
  none: 'Desligado',
  room: 'Quarto',
  hall: 'Salão',
  cathedral: 'Catedral',
  dream: 'Etéreo',
};

export function shouldShowFloatingOverlay(
  input: FloatingOverlayVisibilityInput,
): boolean {
  if (input.platform === null) {
    return false;
  }
  if (input.forceVisible) {
    return true;
  }
  if (input.platform === 'youtube-mobile') {
    return true;
  }
  if (input.viewportWidth <= 900 || input.isCoarsePointer) {
    return true;
  }
  return false;
}

export function clampTriggerTopPercent(percent: number): number {
  if (!Number.isFinite(percent)) {
    return 62;
  }
  return Math.min(84, Math.max(12, Math.round(percent)));
}

function formatPresetSummary(preset: AudioPresetDefinition): string {
  switch (preset.id) {
    case 'normal':
      return 'Som original';
    case '8d-audio':
      return '1.00x · Movimento 8D';
    case 'daycore':
      return '0.81x · Seco/Grave';
    case 'sped-up':
      return '1.15x · Limpo';
    case 'lofi':
      return '0.95x · Vinil quente';
    case 'muffled':
      return 'Abafado 950 Hz';
    case 'underwater':
      return 'Fundo + Eco';
    case 'vintage-radio':
      return 'AM 380–3k Hz';
    case 'bass-boost':
      return '1.00x · +7 dB';
    case 'empty-mall':
      return 'Catedral · Vaporwave';
    case 'concert-hall':
      return 'Salão · Arena';
    case 'phonk-drive':
      return '+6.5 dB · Saturado';
    case 'cassette':
      return 'Fita K7 · Chiado';
    case 'rain':
      return 'Chuva · Quarto';
    case 'storm':
      return 'Tempestade · Trovões';
    default:
      return `${preset.settings.speed.toFixed(2)}x · ${ROOM_SHORT_LABELS[preset.settings.reverbRoom]}`;
  }
}

function formatDb(value: number): string {
  const rounded = Math.round(value * 10) / 10;
  return `${rounded > 0 ? '+' : ''}${rounded.toFixed(1)} dB`;
}

function formatFrequency(hz: number): string {
  if (hz < 1000) {
    return `${Math.round(hz)} Hz`;
  }
  return `${(hz / 1000).toFixed(1)} kHz`;
}

function formatPlatformLabel(platform: SupportedPlatform | null): string {
  return formatPlatformDisplayName(platform);
}

function createWaveIconSvg(doc: Document, className: string): SVGElement {
  const svg = doc.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('fill', 'none');
  svg.setAttribute('stroke', 'currentColor');
  svg.setAttribute('stroke-width', '2');
  svg.setAttribute('stroke-linecap', 'round');
  svg.setAttribute('aria-hidden', 'true');
  svg.setAttribute('class', className);

  const lines = [
    ['4', '10', '4', '14'],
    ['8', '7', '8', '17'],
    ['12', '4', '12', '20'],
    ['16', '7', '16', '17'],
    ['20', '10', '20', '14'],
  ] as const;

  for (const [x1, y1, x2, y2] of lines) {
    const line = doc.createElementNS('http://www.w3.org/2000/svg', 'line');
    line.setAttribute('x1', x1);
    line.setAttribute('y1', y1);
    line.setAttribute('x2', x2);
    line.setAttribute('y2', y2);
    svg.appendChild(line);
  }

  return svg;
}

export class FloatingOverlayController {
  private readonly doc: Document;
  private readonly win: Window;
  private readonly callbacks: FloatingOverlayCallbacks;
  private readonly compatMode?: FloatingOverlayCompatModeOption;

  private host: HTMLElement | null = null;
  private shadowRoot: ShadowRoot | null = null;
  private rootEl: HTMLDivElement | null = null;

  private triggerBtn!: HTMLButtonElement;
  private triggerLabelEl!: HTMLSpanElement;
  private backdropEl!: HTMLDivElement;
  private drawerEl!: HTMLElement;
  private subtitleEl!: HTMLParagraphElement;
  private powerBtn!: HTMLButtonElement;
  private closeBtn!: HTMLButtonElement;
  private adBannerEl!: HTMLDivElement;
  private limitedBannerEl!: HTMLDivElement;
  private drawerTabs = new Map<DrawerTab, HTMLButtonElement>();
  private activeDrawerTab: DrawerTab = 'effects';
  private effectsPanelEl: HTMLDivElement | null = null;
  private actionsPanelEl: HTMLDivElement | null = null;
  private actionsTabDotEl: HTMLSpanElement | null = null;
  private rememberBtn!: HTMLButtonElement;
  private localStudioBtn!: HTMLButtonElement;
  private downloadPlaylistBtn: HTMLButtonElement | null = null;
  private addToPlaylistBtn: HTMLButtonElement | null = null;
  private saveRadioBtn: HTMLButtonElement | null = null;
  private saveRadioResetTimer: ReturnType<typeof setTimeout> | null = null;
  private downloadState: FloatingOverlayDownloadState = { status: 'idle' };
  private customBadgeEl!: HTMLSpanElement;
  private mixBadgeEl!: HTMLSpanElement;
  private mixRowEl: HTMLDivElement | null = null;
  private mixButtons = new Map<AmbiencePresetId | 'none', HTMLButtonElement>();
  private categoryTabs = new Map<CategoryFilter, HTMLButtonElement>();
  private presetGridEl!: HTMLDivElement;
  private presetButtons = new Map<OfficialPresetId, HTMLButtonElement>();
  private customCardBtn!: HTMLButtonElement;
  private customCardBadgeEl!: HTMLSpanElement;
  private customCardSummaryEl!: HTMLSpanElement;

  private savedSectionEl: HTMLElement | null = null;
  private savedListEl!: HTMLDivElement;
  private savedEmptyEl!: HTMLParagraphElement;
  private savedCountEl!: HTMLSpanElement;
  private savedFilterTabs = new Map<CategoryFilter, HTMLButtonElement>();
  private savedFilter: CategoryFilter = 'all';
  private customPresets: readonly CustomPreset[] = [];
  private activeCustomPresetId: string | null = null;
  private lastSavedRenderKey: string | null = null;

  private loopSectionEl: HTMLElement | null = null;
  private loopTrackBtn!: HTMLButtonElement;
  private loopTrackStateEl!: HTMLSpanElement;
  private loopPanelBtn!: HTMLButtonElement;
  private loopPanelStateEl!: HTMLSpanElement;
  private loopPanelEl: HTMLDivElement | null = null;
  private loopPanelOpen = false;
  private loopMarkStartBtn!: HTMLButtonElement;
  private loopMarkEndBtn!: HTMLButtonElement;
  private loopStartInput!: HTMLInputElement;
  private loopEndInput!: HTMLInputElement;
  private loopSectionBtn!: HTMLButtonElement;
  private loopClearBtn!: HTMLButtonElement;

  private sleepSectionEl: HTMLElement | null = null;
  private sleepToggleBtn!: HTMLButtonElement;
  private sleepStateEl!: HTMLSpanElement;
  private sleepPanelEl: HTMLDivElement | null = null;
  private sleepPanelOpen = false;
  private sleepPresetBtns = new Map<number, HTMLButtonElement>();
  private sleepEndBtn!: HTMLButtonElement;
  private sleepCustomInput!: HTMLInputElement;
  private sleepCustomBtn!: HTMLButtonElement;
  private sleepCancelBtn!: HTMLButtonElement;
  private sleepTimerState: SleepTimerState = EMPTY_SLEEP_TIMER_STATE;

  private manualToggleBtn!: HTMLButtonElement;
  private manualMetaEl!: HTMLSpanElement;
  private manualPanelEl!: HTMLDivElement;
  private speedInput!: HTMLInputElement;
  private speedValueEl!: HTMLSpanElement;
  private tapePitchCheckbox!: HTMLInputElement;
  private reverbSelect!: HTMLSelectElement;
  private reverbWetInput!: HTMLInputElement;
  private reverbWetValueEl!: HTMLSpanElement;
  private bassInput!: HTMLInputElement;
  private bassValueEl!: HTMLSpanElement;
  private midInput!: HTMLInputElement;
  private midValueEl!: HTMLSpanElement;
  private trebleInput!: HTMLInputElement;
  private trebleValueEl!: HTMLSpanElement;
  private lowPassInput!: HTMLInputElement;
  private lowPassValueEl!: HTMLSpanElement;
  private highPassInput!: HTMLInputElement;
  private highPassValueEl!: HTMLSpanElement;
  private saturationInput!: HTMLInputElement;
  private saturationValueEl!: HTMLSpanElement;
  private pan8dCheckbox!: HTMLInputElement;
  private pan8dRateContainer!: HTMLDivElement;
  private pan8dRateInput!: HTMLInputElement;
  private pan8dRateValueEl!: HTMLSpanElement;
  private resetBtn!: HTMLButtonElement;

  private mounted = false;
  private disposed = false;
  private visible = false;
  private openState = false;
  private manualExpanded = false;
  private activeCategory: CategoryFilter = 'all';
  private topPercent: number;
  private currentStatus: TabMediaStatus | null = null;

  private dragActive = false;
  private dragStartY = 0;
  private dragStartTopPercent = 62;
  private suppressNextClick = false;
  private isSyncingUi = false;

  private readonly onDocumentKeyDown = (event: KeyboardEvent) => {
    if (this.disposed || !this.openState) return;
    if (event.key === 'Escape') {
      event.preventDefault();
      this.close();
      this.triggerBtn.focus();
    }
  };

  private readonly onGlobalPointerMove = (event: { readonly clientY?: number }) => {
    if (this.disposed || !this.dragActive) return;
    const clientY = event.clientY;
    if (typeof clientY !== 'number') return;

    const deltaY = clientY - this.dragStartY;
    if (Math.abs(deltaY) > 6) {
      this.suppressNextClick = true;
    }

    const viewportH = this.win.innerHeight > 0 ? this.win.innerHeight : 800;
    const nextPercent = clampTriggerTopPercent(
      this.dragStartTopPercent + (deltaY / viewportH) * 100,
    );
    this.topPercent = nextPercent;
    if (this.triggerBtn) {
      this.triggerBtn.style.top = `${nextPercent}%`;
    }
  };

  private readonly onGlobalPointerUp = () => {
    if (!this.dragActive) return;
    this.dragActive = false;
  };

  constructor(options: FloatingOverlayControllerOptions) {
    this.doc = options.doc ?? document;
    this.win = options.win ?? window;
    this.callbacks = options.callbacks;
    this.compatMode = options.compatMode;
    this.topPercent = clampTriggerTopPercent(options.initialTopPercent ?? 62);
  }

  /** Etapa 10.9: sites que refazem a página inteira (SoundCloud) apagam o botão; põe de volta. */
  ensureAttached(): void {
    if (this.disposed || !this.mounted || !this.host || this.host.isConnected) return;
    (this.doc.body ?? this.doc.documentElement)?.appendChild(this.host);
  }

  mount(): void {
    if (this.disposed || this.mounted) {
      return;
    }

    const parent = this.doc.body ?? this.doc.documentElement;
    if (!parent) {
      return;
    }

    const existing = this.doc.getElementById(FLOATING_OVERLAY_HOST_ID);
    existing?.remove();

    const host = this.doc.createElement('div');
    host.id = FLOATING_OVERLAY_HOST_ID;
    host.hidden = !this.visible;

    const shadowRoot = host.attachShadow({ mode: 'open' });
    const styleEl = this.doc.createElement('style');
    styleEl.textContent = FLOATING_OVERLAY_CSS;
    shadowRoot.appendChild(styleEl);

    const root = this.doc.createElement('div');
    root.className = 'sc-root';
    shadowRoot.appendChild(root);

    this.host = host;
    this.shadowRoot = shadowRoot;
    this.rootEl = root;

    this.buildDom(root);
    parent.appendChild(host);

    if (typeof this.doc.addEventListener === 'function') {
      this.doc.addEventListener('keydown', this.onDocumentKeyDown);
      this.doc.addEventListener('pointermove', this.onGlobalPointerMove as EventListener);
      this.doc.addEventListener('pointerup', this.onGlobalPointerUp);
      this.doc.addEventListener('pointercancel', this.onGlobalPointerUp);
    }

    this.mounted = true;
    this.renderSavedPresets();
    if (this.currentStatus) {
      this.update(this.currentStatus, { visible: this.visible });
    }
  }

  setVisible(visible: boolean): void {
    if (this.disposed) return;
    this.visible = visible;
    if (!visible && this.openState) {
      this.openState = false;
    }
    if (this.host) {
      this.host.hidden = !visible;
    }
    this.syncOpenState();
  }

  open(): void {
    if (this.disposed || !this.mounted || !this.visible) return;
    this.openState = true;
    this.applyDrawerTab('effects');
    this.syncOpenState();
    this.callbacks.onRequestCustomPresets?.();
  }

  /**
   * Atualiza a lista do bloco "Seus salvos". O id ativo so e exibido enquanto
   * o efeito atual for um ajuste personalizado (presetId 'custom').
   */
  setCustomPresets(
    presets: readonly CustomPreset[],
    activeCustomPresetId?: string | null,
  ): void {
    if (this.disposed) return;
    this.customPresets = [...presets];
    if (activeCustomPresetId !== undefined) {
      this.activeCustomPresetId = activeCustomPresetId;
    }
    if (
      this.activeCustomPresetId !== null &&
      !this.customPresets.some((p) => p.id === this.activeCustomPresetId)
    ) {
      this.activeCustomPresetId = null;
    }
    this.renderSavedPresets();
  }

  /** Personalizado salvo ativo agora (o que foi aplicado por último), se houver. */
  getActiveCustomPreset(): CustomPreset | null {
    const settings = this.currentStatus?.settings;
    if (!settings || !settings.enabled || settings.presetId !== 'custom') return null;
    return this.customPresets.find((p) => p.id === this.activeCustomPresetId) ?? null;
  }

  getCustomPresets(): readonly CustomPreset[] {
    return this.customPresets;
  }

  close(): void {
    if (this.disposed || !this.mounted) return;
    this.openState = false;
    this.syncOpenState();
  }

  toggle(): void {
    if (this.openState) {
      this.close();
    } else {
      this.open();
    }
  }

  isOpen(): boolean {
    return this.openState;
  }

  update(status: TabMediaStatus, options?: { readonly visible?: boolean }): void {
    if (this.disposed) return;
    this.currentStatus = status;

    if (typeof options?.visible === 'boolean') {
      this.setVisible(options.visible);
    }

    if (!this.mounted) {
      return;
    }

    this.isSyncingUi = true;
    try {
      const { settings } = status;
      const isEffectOn = settings.enabled && settings.presetId !== 'normal';

      this.triggerBtn.classList.toggle('sc-trigger--active', isEffectOn);
      this.triggerLabelEl.textContent = isEffectOn
        ? `${settings.speed.toFixed(2)}x`
        : 'OFF';

      const platformLabel = formatPlatformLabel(status.platform);
      this.subtitleEl.textContent = status.trackTitle
        ? `${platformLabel} · ${status.trackTitle}`
        : platformLabel;

      this.powerBtn.textContent = isEffectOn ? 'Ativo' : 'Desligado';
      this.powerBtn.setAttribute('aria-pressed', String(isEffectOn));
      this.powerBtn.classList.toggle('sc-btn--power-on', isEffectOn);

      this.adBannerEl.hidden = !status.adPlaying;
      this.limitedBannerEl.hidden = !status.effectsLimited;

      const canRemember = status.supported && Boolean(status.videoKey);
      this.rememberBtn.disabled = !canRemember;
      this.rememberBtn.setAttribute('aria-pressed', String(status.rememberedForVideo));
      this.rememberBtn.classList.toggle('sc-btn--remember-on', status.rememberedForVideo);
      this.rememberBtn.textContent = status.rememberedForVideo
        ? 'Lembrado'
        : 'Lembrar música';

      this.syncDownloadButtonUi();
      this.syncSaveRadioButtonUi();
      this.syncLoopUi(status);
      this.syncSleepTimerUi();

      this.customBadgeEl.hidden = !(
        settings.enabled && settings.presetId === 'custom'
      );

      // Fase 6: fileira "Misturar com ambiente" e selo com o nome da mistura
      // Etapa 7.7: também com um personalizado salvo de Slowed/Nightcore ativo
      const activeCustom = this.getActiveCustomPreset();
      const mixBase = mixBaseForCustom(settings, activeCustom);
      const showMix = canMixAmbiences(settings, mixBase);
      const mixed = currentAmbiences(settings, mixBase);
      if (this.mixRowEl) {
        this.mixRowEl.hidden = !showMix;
        // Fase 7: até 2 ambientes; chip que não combina fica apagado com o motivo no título
        for (const [key, chip] of this.mixButtons) {
          const state =
            key === 'none'
              ? { active: mixed.length === 0, disabled: false, reason: null }
              : getAmbienceChipState(settings, key, mixBase);
          chip.setAttribute('aria-pressed', String(state.active));
          chip.classList.toggle('sc-tab--mix-active', state.active);
          chip.classList.toggle('sc-tab--mix-disabled', state.disabled);
          if (state.disabled) {
            chip.setAttribute('aria-disabled', 'true');
          } else {
            chip.removeAttribute('aria-disabled');
          }
          chip.title = state.reason ?? chip.dataset.defaultTitle ?? '';
        }
      }
      const mixLabel = mixLabelForCurrent(settings, activeCustom?.name ?? null, mixBase);
      this.mixBadgeEl.hidden = mixLabel === '';
      this.mixBadgeEl.textContent = mixLabel;
      this.mixBadgeEl.title = mixLabel;

      for (const preset of OFFICIAL_PRESETS) {
        const btn = this.presetButtons.get(preset.id as OfficialPresetId);
        if (!btn) continue;

        const active =
          preset.id === 'normal'
            ? !settings.enabled || settings.presetId === 'normal'
            : settings.enabled && settings.presetId === preset.id;

        btn.setAttribute('aria-pressed', String(active));
        btn.classList.remove(
          'sc-preset-card--active-neutral',
          'sc-preset-card--active-slowed',
          'sc-preset-card--active-nightcore',
          'sc-preset-card--active-atmospheric',
        );
        if (active) {
          btn.classList.add(`sc-preset-card--active-${preset.family}`);
        }

        const badge = btn.querySelector<HTMLSpanElement>('[data-badge="active"]');
        if (badge) {
          badge.hidden = !active;
        }
      }

      const isCustomActive = settings.enabled && settings.presetId === 'custom';
      if (!isCustomActive) {
        this.activeCustomPresetId = null;
      }
      this.renderSavedPresets();
      this.customCardBtn.setAttribute('aria-pressed', String(isCustomActive));
      this.customCardBtn.classList.toggle('sc-preset-card--active-custom', isCustomActive);
      this.customCardBadgeEl.hidden = !isCustomActive;
      this.customCardSummaryEl.textContent = isCustomActive
        ? `${settings.speed.toFixed(2)}x · ${ROOM_SHORT_LABELS[settings.reverbRoom]}`
        : 'Ajuste manual livre';
      this.customCardBtn.hidden =
        this.activeCategory !== 'all' && !isCustomActive;

      const reverbPct = Math.round(settings.reverbWet * 100);
      this.manualMetaEl.textContent = `${settings.speed.toFixed(2)}x · Eco ${reverbPct}%`;

      this.speedInput.value = String(settings.speed);
      this.speedValueEl.textContent = `${settings.speed.toFixed(2)}x`;

      this.tapePitchCheckbox.checked = !settings.preservePitch;

      this.reverbSelect.value = settings.reverbRoom;
      this.reverbWetInput.disabled = settings.reverbRoom === 'none';
      this.reverbWetInput.value = String(reverbPct);
      this.reverbWetValueEl.textContent = `${reverbPct}%`;

      this.bassInput.value = String(settings.bassBoostDb);
      this.bassValueEl.textContent = formatDb(settings.bassBoostDb);

      this.midInput.value = String(settings.midGainDb);
      this.midValueEl.textContent = formatDb(settings.midGainDb);

      this.trebleInput.value = String(settings.trebleGainDb);
      this.trebleValueEl.textContent = formatDb(settings.trebleGainDb);

      this.lowPassInput.value = String(settings.lowPassHz);
      this.lowPassValueEl.textContent = formatFrequency(settings.lowPassHz);

      this.highPassInput.value = String(settings.highPassHz);
      this.highPassValueEl.textContent = formatFrequency(settings.highPassHz);

      const satPct = Math.round(settings.saturation * 100);
      this.saturationInput.value = String(satPct);
      this.saturationValueEl.textContent = `${satPct}%`;

      this.pan8dCheckbox.checked = settings.pan8dEnabled;
      this.pan8dRateContainer.hidden = !settings.pan8dEnabled;
      this.pan8dRateInput.value = String(settings.pan8dRateHz);
      this.pan8dRateValueEl.textContent = `${settings.pan8dRateHz.toFixed(2)} Hz`;
    } finally {
      this.isSyncingUi = false;
    }
  }

  setDownloadState(state: FloatingOverlayDownloadState): void {
    if (this.disposed) return;
    this.downloadState = state;
    this.syncDownloadButtonUi();
  }

  setSleepTimerState(state: SleepTimerState): void {
    if (this.disposed) return;
    this.sleepTimerState = state;
    if (this.mounted) {
      this.syncSleepTimerUi();
    }
  }

  getShadowRoot(): ShadowRoot | null {
    return this.shadowRoot;
  }

  dispose(): void {
    if (this.disposed) return;
    this.disposed = true;
    this.mounted = false;
    this.openState = false;
    this.visible = false;

    if (typeof this.doc.removeEventListener === 'function') {
      this.doc.removeEventListener('keydown', this.onDocumentKeyDown);
      this.doc.removeEventListener('pointermove', this.onGlobalPointerMove as EventListener);
      this.doc.removeEventListener('pointerup', this.onGlobalPointerUp);
      this.doc.removeEventListener('pointercancel', this.onGlobalPointerUp);
    }

    this.host?.remove();
    this.host = null;
    this.shadowRoot = null;
    this.rootEl = null;
    this.categoryTabs.clear();
    this.drawerTabs.clear();
    this.activeDrawerTab = 'effects';
    this.effectsPanelEl = null;
    this.actionsPanelEl = null;
    this.actionsTabDotEl = null;
    this.presetButtons.clear();
    this.savedFilterTabs.clear();
    this.savedSectionEl = null;
    this.lastSavedRenderKey = null;
    this.downloadPlaylistBtn = null;
    this.addToPlaylistBtn = null;
    this.saveRadioBtn = null;
    this.sleepSectionEl = null;
    this.sleepPanelEl = null;
    this.sleepPresetBtns.clear();
    if (this.saveRadioResetTimer !== null) {
      clearTimeout(this.saveRadioResetTimer);
      this.saveRadioResetTimer = null;
    }
  }

  private syncSaveRadioButtonUi(): void {
    const btn = this.saveRadioBtn;
    if (!btn) return;
    const isYtMusic = Boolean(
      this.currentStatus?.supported && this.currentStatus.platform === 'youtube-music',
    );
    btn.hidden = !isYtMusic;
    btn.disabled = !isYtMusic;
  }

  private syncDownloadButtonUi(): void {
    const btn = this.downloadPlaylistBtn;
    if (!btn) return;
    const status = this.currentStatus;
    const canDownload = Boolean(
      status?.supported &&
        (status.platform === 'youtube-mobile' || status.platform === 'youtube-music') &&
        status.videoKey,
    );

    btn.classList.remove(
      'sc-btn--download-busy',
      'sc-btn--download-done',
      'sc-btn--download-error',
    );

    switch (this.downloadState.status) {
      case 'busy':
        btn.classList.add('sc-btn--download-busy');
        btn.textContent = this.downloadState.label ?? 'Baixando áudio...';
        btn.disabled = true;
        break;
      case 'done':
        btn.classList.add('sc-btn--download-done');
        btn.textContent = this.downloadState.label ?? '✓ Baixado com sucesso';
        btn.disabled = true;
        break;
      case 'error':
        btn.classList.add('sc-btn--download-error');
        btn.textContent =
          this.downloadState.label ?? 'Erro ao baixar · Tentar novamente';
        btn.disabled = !canDownload;
        break;
      case 'idle':
      default:
        btn.textContent =
          this.downloadState.label ?? 'Baixar áudio p/ Minha Playlist';
        btn.disabled = !canDownload;
        break;
    }

    if (this.addToPlaylistBtn) {
      const showAdd = canDownload && this.downloadState.status === 'done';
      this.addToPlaylistBtn.hidden = !showAdd;
      this.addToPlaylistBtn.disabled = !showAdd;
    }

    if (this.actionsTabDotEl) {
      const status = this.downloadState.status;
      this.actionsTabDotEl.hidden = status !== 'busy' && status !== 'done';
      this.actionsTabDotEl.classList.toggle(
        'sc-drawer-tab-dot--busy',
        status === 'busy',
      );
    }
  }

  /**
   * Fase 10: "Repetir" numa linha só — "Repetir música" (um toque) e "Trecho", que abre
   * as opções de início/fim só quando a pessoa quer.
   */
  private buildLoopSection(body: HTMLElement): void {
    const section = this.doc.createElement('section');
    section.className = 'sc-loop';
    section.dataset.loopSection = 'true';
    section.setAttribute('aria-label', 'Repetir');

    const makeBtn = (label: string, onClick: () => void): HTMLButtonElement => {
      const btn = this.doc.createElement('button');
      btn.type = 'button';
      btn.className = 'sc-btn';
      btn.textContent = label;
      btn.addEventListener('click', onClick);
      return btn;
    };
    /** Botão de duas linhas: nome em cima, estado embaixo. */
    const makeMainBtn = (name: string, onClick: () => void): [HTMLButtonElement, HTMLSpanElement] => {
      const btn = makeBtn('', onClick);
      btn.classList.add('sc-loop-main');
      const nameEl = this.doc.createElement('span');
      nameEl.className = 'sc-loop-name';
      nameEl.textContent = name;
      const stateEl = this.doc.createElement('span');
      stateEl.className = 'sc-loop-state';
      btn.append(nameEl, stateEl);
      return [btn, stateEl];
    };
    const currentLoop = (): LoopState => this.currentStatus?.loop ?? EMPTY_LOOP_STATE;

    const row = this.doc.createElement('div');
    row.className = 'sc-loop-row';
    [this.loopTrackBtn, this.loopTrackStateEl] = makeMainBtn('Repetir música', () => {
      const loop = currentLoop();
      this.callbacks.onLoopChange?.({ ...loop, repeatTrack: !loop.repeatTrack });
    });
    this.loopTrackBtn.setAttribute('aria-pressed', 'false');
    [this.loopPanelBtn, this.loopPanelStateEl] = makeMainBtn('Trecho', () => {
      this.loopPanelOpen = !this.loopPanelOpen;
      this.syncLoopPanel();
    });
    this.loopPanelBtn.setAttribute('aria-expanded', 'false');
    row.append(this.loopTrackBtn, this.loopPanelBtn);
    section.appendChild(row);

    const grid = this.doc.createElement('div');
    grid.className = 'sc-loop-grid';
    grid.hidden = true;
    this.loopPanelEl = grid;

    this.loopMarkStartBtn = makeBtn('Marcar início', () =>
      this.callbacks.onMarkLoopPoint?.('start'),
    );
    this.loopMarkEndBtn = makeBtn('Marcar fim', () => this.callbacks.onMarkLoopPoint?.('end'));

    const makeTimeField = (point: LoopPoint, label: string): [HTMLLabelElement, HTMLInputElement] => {
      const field = this.doc.createElement('label');
      field.className = 'sc-loop-time';
      const text = this.doc.createElement('span');
      text.textContent = label;
      const input = this.doc.createElement('input');
      input.type = 'text';
      input.inputMode = 'decimal';
      input.className = 'sc-loop-input';
      input.placeholder = point === 'start' ? '0:00' : '0:30';
      input.setAttribute('aria-label', `${label} do trecho`);
      const commit = () => {
        const loop = currentLoop();
        const duration = this.currentStatus?.duration ?? undefined;
        const next = applyTypedLoopTime(loop, point, input.value, duration);
        if (next === null) {
          input.value = formatSectionPoint(loop, point);
          return;
        }
        this.callbacks.onLoopChange?.(next);
      };
      input.addEventListener('change', commit);
      input.addEventListener('keydown', (event) => {
        if (event.key === 'Enter') {
          event.preventDefault();
          input.blur();
        }
      });
      field.append(text, input);
      return [field, input];
    };
    const [startField, startInput] = makeTimeField('start', 'Início');
    const [endField, endInput] = makeTimeField('end', 'Fim');
    this.loopStartInput = startInput;
    this.loopEndInput = endInput;

    this.loopSectionBtn = makeBtn('Repetir trecho: Desligado', () => {
      const loop = currentLoop();
      if (!loop.section) return;
      this.callbacks.onLoopChange?.({ ...loop, sectionActive: !loop.sectionActive });
    });
    this.loopSectionBtn.setAttribute('aria-pressed', 'false');
    this.loopClearBtn = makeBtn('Limpar trecho', () => {
      const loop = currentLoop();
      this.callbacks.onLoopChange?.({ ...loop, section: null, sectionActive: false });
    });

    grid.append(
      this.loopMarkStartBtn,
      this.loopMarkEndBtn,
      startField,
      endField,
      this.loopSectionBtn,
      this.loopClearBtn,
    );
    section.appendChild(grid);
    this.loopSectionEl = section;
    body.appendChild(section);
  }

  private syncLoopPanel(): void {
    if (!this.loopPanelEl) return;
    this.loopPanelEl.hidden = !this.loopPanelOpen;
    this.loopPanelBtn.setAttribute('aria-expanded', String(this.loopPanelOpen));
    this.loopPanelBtn.classList.toggle('sc-loop-main--open', this.loopPanelOpen);
  }

  private syncLoopUi(status: TabMediaStatus): void {
    if (!this.loopSectionEl) return;
    const loop = status.loop ?? EMPTY_LOOP_STATE;
    const usable = status.supported && status.hasVideoElement && status.platform !== 'tab-capture';
    const hasSection = loop.section !== null;
    const sectionOn = hasSection && loop.sectionActive;

    this.loopTrackBtn.disabled = !usable;
    this.loopTrackStateEl.textContent = loop.repeatTrack ? 'Ligado' : 'Desligado';
    this.loopTrackBtn.setAttribute('aria-pressed', String(loop.repeatTrack));
    this.loopTrackBtn.classList.toggle('sc-btn--loop-on', loop.repeatTrack);

    this.loopPanelBtn.disabled = !usable;
    this.loopPanelStateEl.textContent = formatSectionSummary(loop);
    this.loopPanelBtn.classList.toggle('sc-btn--loop-on', sectionOn);
    this.syncLoopPanel();

    this.loopMarkStartBtn.disabled = !usable;
    this.loopMarkEndBtn.disabled = !usable;
    this.loopStartInput.disabled = !usable;
    this.loopEndInput.disabled = !usable;

    // não apaga o que a pessoa está digitando
    const active = this.shadowRoot?.activeElement ?? null;
    if (active !== this.loopStartInput) {
      this.loopStartInput.value = formatSectionPoint(loop, 'start');
    }
    if (active !== this.loopEndInput) {
      this.loopEndInput.value = formatSectionPoint(loop, 'end');
    }

    this.loopSectionBtn.disabled = !usable || !hasSection;
    this.loopSectionBtn.textContent = `Repetir trecho: ${sectionOn ? 'Ligado' : 'Desligado'}`;
    this.loopSectionBtn.setAttribute('aria-pressed', String(sectionOn));
    this.loopSectionBtn.classList.toggle('sc-btn--loop-on', sectionOn);
    this.loopClearBtn.disabled = !usable || !hasSection;
  }

  private buildSleepSection(body: HTMLElement): void {
    const section = this.doc.createElement('section');
    section.className = 'sc-loop';
    section.dataset.sleepSection = 'true';
    section.setAttribute('aria-label', 'Timer para dormir');

    const toggleBtn = this.doc.createElement('button');
    toggleBtn.type = 'button';
    toggleBtn.className = 'sc-btn sc-loop-main';
    const nameEl = this.doc.createElement('span');
    nameEl.className = 'sc-loop-name';
    nameEl.textContent = 'Timer para dormir';
    const stateEl = this.doc.createElement('span');
    stateEl.className = 'sc-loop-state';
    stateEl.textContent = 'Desligado';
    toggleBtn.append(nameEl, stateEl);
    toggleBtn.setAttribute('aria-expanded', 'false');
    toggleBtn.addEventListener('click', () => {
      this.sleepPanelOpen = !this.sleepPanelOpen;
      this.syncSleepTimerUi();
    });
    this.sleepToggleBtn = toggleBtn;
    this.sleepStateEl = stateEl;
    section.appendChild(toggleBtn);

    const panel = this.doc.createElement('div');
    panel.className = 'sc-sleep-panel';
    panel.hidden = true;
    this.sleepPanelEl = panel;

    const presetsRow = this.doc.createElement('div');
    presetsRow.className = 'sc-sleep-presets';
    for (const mins of SLEEP_TIMER_PRESET_MINUTES) {
      const btn = this.doc.createElement('button');
      btn.type = 'button';
      btn.className = 'sc-btn';
      btn.textContent = `${mins}m`;
      btn.addEventListener('click', () => this.callbacks.onStartSleepMinutes?.(mins));
      this.sleepPresetBtns.set(mins, btn);
      presetsRow.appendChild(btn);
    }
    const endBtn = this.doc.createElement('button');
    endBtn.type = 'button';
    endBtn.className = 'sc-btn';
    endBtn.textContent = 'Fim';
    endBtn.setAttribute('aria-label', 'Fim desta música');
    endBtn.addEventListener('click', () => this.callbacks.onStartSleepEndOfTrack?.());
    this.sleepEndBtn = endBtn;
    presetsRow.appendChild(endBtn);
    panel.appendChild(presetsRow);

    const customRow = this.doc.createElement('div');
    customRow.className = 'sc-sleep-custom';
    const customInput = this.doc.createElement('input');
    customInput.type = 'number';
    customInput.min = '1';
    customInput.max = '480';
    customInput.placeholder = 'Outro (min)';
    customInput.className = 'sc-loop-input';
    customInput.setAttribute('aria-label', 'Outro tempo em minutos');
    const customBtn = this.doc.createElement('button');
    customBtn.type = 'button';
    customBtn.className = 'sc-btn';
    customBtn.textContent = 'Iniciar';
    customBtn.addEventListener('click', () => {
      const mins = parseCustomSleepMinutes(customInput.value);
      if (mins === null) return;
      customInput.value = '';
      this.callbacks.onStartSleepMinutes?.(mins);
    });
    this.sleepCustomInput = customInput;
    this.sleepCustomBtn = customBtn;
    customRow.append(customInput, customBtn);
    panel.appendChild(customRow);

    const cancelBtn = this.doc.createElement('button');
    cancelBtn.type = 'button';
    cancelBtn.className = 'sc-btn';
    cancelBtn.textContent = 'Desligar';
    cancelBtn.hidden = true;
    cancelBtn.addEventListener('click', () => this.callbacks.onCancelSleepTimer?.());
    this.sleepCancelBtn = cancelBtn;
    panel.appendChild(cancelBtn);

    section.appendChild(panel);
    this.sleepSectionEl = section;
    body.appendChild(section);
  }

  private syncSleepTimerUi(): void {
    if (!this.sleepSectionEl || !this.sleepPanelEl) return;
    const sleep = this.sleepTimerState;
    const remMs = liveSleepTimerRemainingMs(sleep);
    const label =
      sleep.mode === 'duration'
        ? sleep.fadeStarted
          ? `Abaixando · ${formatSleepTimerRemaining(remMs)}`
          : `Faltam ${formatSleepTimerRemaining(remMs)}`
        : sleep.mode === 'end-of-track'
          ? 'Fim desta música'
          : 'Desligado';
    this.sleepStateEl.textContent = label;
    this.sleepToggleBtn.classList.toggle('sc-btn--loop-on', sleep.active);
    this.sleepToggleBtn.setAttribute('aria-expanded', String(this.sleepPanelOpen));
    this.sleepToggleBtn.classList.toggle('sc-loop-main--open', this.sleepPanelOpen);
    this.sleepPanelEl.hidden = !this.sleepPanelOpen;

    const totalMinutes =
      sleep.mode === 'duration' ? Math.round(sleep.totalDurationMs / 60_000) : -1;
    for (const [mins, btn] of this.sleepPresetBtns) {
      const selected = totalMinutes === mins;
      btn.setAttribute('aria-pressed', String(selected));
      btn.classList.toggle('sc-btn--loop-on', selected);
    }
    const endSelected = sleep.mode === 'end-of-track';
    this.sleepEndBtn.setAttribute('aria-pressed', String(endSelected));
    this.sleepEndBtn.classList.toggle('sc-btn--loop-on', endSelected);
    this.sleepCancelBtn.hidden = !sleep.active;
  }

  private syncOpenState(): void {
    if (!this.mounted) return;
    const shown = this.visible && this.openState;
    this.backdropEl.hidden = !shown;
    this.drawerEl.hidden = !shown;
    this.drawerEl.classList.toggle('sc-drawer--closed', !shown);
    this.triggerBtn.setAttribute('aria-expanded', String(shown));
  }

  private applyDrawerTab(tab: DrawerTab): void {
    this.activeDrawerTab = tab;
    for (const [tabId, tabBtn] of this.drawerTabs) {
      const isSelected = tabId === tab;
      tabBtn.setAttribute('aria-selected', String(isSelected));
      tabBtn.tabIndex = isSelected ? 0 : -1;
      tabBtn.classList.toggle('sc-drawer-tab--active', isSelected);
    }
    if (this.effectsPanelEl) {
      this.effectsPanelEl.hidden = tab !== 'effects';
    }
    if (this.actionsPanelEl) {
      this.actionsPanelEl.hidden = tab !== 'actions';
    }
  }

  private applyCategoryFilter(category: CategoryFilter): void {
    this.activeCategory = category;
    for (const [tabId, tabBtn] of this.categoryTabs) {
      const isSelected = tabId === category;
      tabBtn.setAttribute('aria-pressed', String(isSelected));
      tabBtn.classList.toggle('sc-tab--active', isSelected);
    }

    for (const preset of OFFICIAL_PRESETS) {
      const cardBtn = this.presetButtons.get(preset.id as OfficialPresetId);
      if (!cardBtn) continue;
      const shouldShow =
        category === 'all' || preset.family === category || preset.id === 'normal';
      cardBtn.hidden = !shouldShow;
    }

    const isCustomActive = Boolean(
      this.currentStatus?.settings.enabled &&
        this.currentStatus.settings.presetId === 'custom',
    );
    this.customCardBtn.hidden = category !== 'all' && !isCustomActive;
  }

  private applySavedFilter(filter: CategoryFilter): void {
    this.savedFilter = filter;
    for (const [tabId, tabBtn] of this.savedFilterTabs) {
      const isSelected = tabId === filter;
      tabBtn.setAttribute('aria-pressed', String(isSelected));
      tabBtn.classList.toggle('sc-saved-pill--active', isSelected);
    }
    this.renderSavedPresets();
  }

  /** Fase 6: chips "Nenhum" + ambientes, mostrados só com preset de velocidade ligado. */
  private buildMixRow(body: HTMLElement): void {
    const onSelectAmbience = this.callbacks.onSelectAmbience;
    if (!onSelectAmbience) return;

    const row = this.doc.createElement('div');
    row.className = 'sc-mix';
    row.setAttribute('role', 'group');
    row.setAttribute('aria-label', 'Misturar com ambiente');
    row.hidden = true;

    const title = this.doc.createElement('p');
    title.className = 'sc-mix-title';
    title.textContent = 'Misturar com ambiente (até 2):';
    row.appendChild(title);

    const chips = this.doc.createElement('div');
    chips.className = 'sc-tabs';
    for (const ambienceId of [null, ...AMBIENCE_PRESET_IDS] as const) {
      const chip = this.doc.createElement('button');
      chip.type = 'button';
      chip.className = 'sc-tab';
      chip.dataset.ambienceId = ambienceId ?? 'none';
      chip.setAttribute('aria-pressed', 'false');
      if (ambienceId === null) {
        chip.textContent = 'Nenhum';
        chip.title = 'Sem ambiente: só a velocidade do preset';
      } else {
        const preset = getPresetById(ambienceId);
        chip.textContent = preset.shortLabel;
        chip.title = preset.description;
      }
      chip.dataset.defaultTitle = chip.title;
      chip.addEventListener('click', () => {
        if (chip.getAttribute('aria-disabled') === 'true') return;
        onSelectAmbience(ambienceId);
      });
      this.mixButtons.set(ambienceId ?? 'none', chip);
      chips.appendChild(chip);
    }
    row.appendChild(chips);

    this.mixRowEl = row;
    body.appendChild(row);
  }

  private renderSavedPresets(): void {
    if (!this.mounted || !this.savedSectionEl) return;

    const settings = this.currentStatus?.settings;
    const isCustomActive = Boolean(
      settings && settings.enabled && settings.presetId === 'custom',
    );
    const activeId = isCustomActive ? this.activeCustomPresetId : null;

    const renderKey = JSON.stringify([
      this.savedFilter,
      activeId,
      this.customPresets.map((p) => [
        p.id,
        p.name,
        p.family ?? null,
        p.settings.speed,
        p.settings.reverbRoom,
      ]),
    ]);
    if (renderKey === this.lastSavedRenderKey) return;
    this.lastSavedRenderKey = renderKey;

    this.savedCountEl.textContent = String(this.customPresets.length);

    const visible = this.customPresets.filter(
      (preset) => this.savedFilter === 'all' || preset.family === this.savedFilter,
    );

    this.savedListEl.replaceChildren();
    for (const preset of visible) {
      const isActive = preset.id === activeId;
      const cardBtn = this.doc.createElement('button');
      cardBtn.type = 'button';
      cardBtn.className = isActive
        ? 'sc-preset-card sc-preset-card--active-custom'
        : 'sc-preset-card';
      cardBtn.dataset.savedPresetId = preset.id;
      cardBtn.setAttribute('aria-pressed', String(isActive));

      const topRow = this.doc.createElement('div');
      topRow.className = 'sc-preset-top';

      const nameEl = this.doc.createElement('span');
      nameEl.className = 'sc-preset-name sc-saved-name';
      nameEl.textContent = preset.name;

      const badge = this.doc.createElement('span');
      badge.className = 'sc-preset-badge';
      badge.dataset.badge = 'active';
      badge.hidden = !isActive;
      badge.textContent = 'Ativo';

      topRow.appendChild(nameEl);
      topRow.appendChild(badge);

      const summaryEl = this.doc.createElement('span');
      summaryEl.className = 'sc-preset-summary';
      summaryEl.textContent = `${preset.settings.speed.toFixed(2)}x · ${
        ROOM_SHORT_LABELS[preset.settings.reverbRoom]
      }`;

      cardBtn.appendChild(topRow);
      cardBtn.appendChild(summaryEl);
      cardBtn.addEventListener('click', () => {
        this.activeCustomPresetId = preset.id;
        this.callbacks.onApplyCustomPreset?.(preset);
        this.renderSavedPresets();
      });
      this.savedListEl.appendChild(cardBtn);
    }

    if (this.customPresets.length === 0) {
      this.savedEmptyEl.textContent =
        'Nenhum preset salvo ainda. Salve um no Estúdio.';
      this.savedEmptyEl.hidden = false;
    } else if (visible.length === 0) {
      this.savedEmptyEl.textContent = 'Nenhum preset salvo nesta categoria.';
      this.savedEmptyEl.hidden = false;
    } else {
      this.savedEmptyEl.hidden = true;
    }
  }

  private buildSavedPresetsSection(body: HTMLElement): void {
    const section = this.doc.createElement('section');
    section.className = 'sc-saved';
    section.setAttribute('aria-label', 'Seus presets salvos');

    const head = this.doc.createElement('div');
    head.className = 'sc-section-head';

    const title = this.doc.createElement('h3');
    title.className = 'sc-section-title';
    title.textContent = 'Seus salvos';

    this.savedCountEl = this.doc.createElement('span');
    this.savedCountEl.className = 'sc-saved-count';
    this.savedCountEl.textContent = '0';

    head.appendChild(title);
    head.appendChild(this.savedCountEl);
    section.appendChild(head);

    const pills = this.doc.createElement('div');
    pills.className = 'sc-saved-pills';
    pills.setAttribute('role', 'group');
    pills.setAttribute('aria-label', 'Filtrar presets salvos por estilo');
    for (const tab of SAVED_FILTER_TABS) {
      const pill = this.doc.createElement('button');
      pill.type = 'button';
      pill.className =
        tab.id === 'all' ? 'sc-saved-pill sc-saved-pill--active' : 'sc-saved-pill';
      pill.textContent = tab.label;
      pill.setAttribute('aria-pressed', String(tab.id === 'all'));
      pill.addEventListener('click', () => this.applySavedFilter(tab.id));
      this.savedFilterTabs.set(tab.id, pill);
      pills.appendChild(pill);
    }
    section.appendChild(pills);

    this.savedListEl = this.doc.createElement('div');
    this.savedListEl.className = 'sc-preset-grid sc-saved-grid';
    section.appendChild(this.savedListEl);

    this.savedEmptyEl = this.doc.createElement('p');
    this.savedEmptyEl.className = 'sc-field-hint';
    section.appendChild(this.savedEmptyEl);

    this.savedSectionEl = section;
    body.appendChild(section);
  }

  private emitManualChange(patch: Partial<AudioSettings>): void {
    if (this.isSyncingUi) return;
    this.callbacks.onManualChange(patch);
  }

  private buildDom(root: HTMLDivElement): void {
    // Botao flutuante preso na borda direita
    this.triggerBtn = this.doc.createElement('button');
    this.triggerBtn.type = 'button';
    this.triggerBtn.className = 'sc-trigger';
    this.triggerBtn.style.top = `${this.topPercent}%`;
    this.triggerBtn.setAttribute('aria-label', 'Abrir controles do SlowCore Studio');
    this.triggerBtn.setAttribute('aria-expanded', 'false');
    this.triggerBtn.appendChild(createWaveIconSvg(this.doc, 'sc-trigger-icon'));

    this.triggerLabelEl = this.doc.createElement('span');
    this.triggerLabelEl.textContent = 'OFF';
    this.triggerBtn.appendChild(this.triggerLabelEl);

    this.triggerBtn.addEventListener('pointerdown', (rawEvent) => {
      const event = rawEvent as { readonly clientY?: number; readonly pointerId?: number };
      if (typeof event.clientY !== 'number') return;
      this.dragActive = true;
      this.suppressNextClick = false;
      this.dragStartY = event.clientY;
      this.dragStartTopPercent = this.topPercent;
      if (
        typeof this.triggerBtn.setPointerCapture === 'function' &&
        typeof event.pointerId === 'number'
      ) {
        try {
          this.triggerBtn.setPointerCapture(event.pointerId);
        } catch {
          // Ignora captura quando pointerId sintetico nao esta ativo no DOM
        }
      }
    });

    this.triggerBtn.addEventListener('click', () => {
      if (this.suppressNextClick) {
        this.suppressNextClick = false;
        return;
      }
      this.toggle();
    });

    // Backdrop para fechar tocando fora
    this.backdropEl = this.doc.createElement('div');
    this.backdropEl.className = 'sc-backdrop';
    this.backdropEl.hidden = true;
    this.backdropEl.addEventListener('click', () => this.close());

    // Gaveta lateral
    this.drawerEl = this.doc.createElement('aside');
    this.drawerEl.className = 'sc-drawer sc-drawer--closed';
    this.drawerEl.hidden = true;
    this.drawerEl.setAttribute('role', 'dialog');
    this.drawerEl.setAttribute('aria-modal', 'true');
    this.drawerEl.setAttribute('aria-label', 'Controles do SlowCore Studio');

    const header = this.doc.createElement('header');
    header.className = 'sc-drawer-header';

    const brand = this.doc.createElement('div');
    brand.className = 'sc-brand';

    const badge = this.doc.createElement('div');
    badge.className = 'sc-brand-badge';
    badge.appendChild(createWaveIconSvg(this.doc, 'sc-trigger-icon'));

    const brandText = this.doc.createElement('div');
    brandText.className = 'sc-brand-text';

    const titleEl = this.doc.createElement('h2');
    titleEl.className = 'sc-title';
    titleEl.textContent = 'SlowCore';

    this.subtitleEl = this.doc.createElement('p');
    this.subtitleEl.className = 'sc-subtitle';
    this.subtitleEl.textContent = 'YouTube Mobile';

    brandText.appendChild(titleEl);
    brandText.appendChild(this.subtitleEl);
    brand.appendChild(badge);
    brand.appendChild(brandText);

    const headerActions = this.doc.createElement('div');
    headerActions.className = 'sc-header-actions';

    this.powerBtn = this.doc.createElement('button');
    this.powerBtn.type = 'button';
    this.powerBtn.className = 'sc-btn sc-btn--pill';
    this.powerBtn.setAttribute('aria-pressed', 'false');
    this.powerBtn.textContent = 'Desligado';
    this.powerBtn.addEventListener('click', () => this.callbacks.onTogglePower());

    this.closeBtn = this.doc.createElement('button');
    this.closeBtn.type = 'button';
    this.closeBtn.className = 'sc-btn sc-btn--icon';
    this.closeBtn.setAttribute('aria-label', 'Fechar painel');
    this.closeBtn.textContent = '✕';
    this.closeBtn.addEventListener('click', () => this.close());

    headerActions.appendChild(this.powerBtn);
    headerActions.appendChild(this.closeBtn);
    header.appendChild(brand);
    header.appendChild(headerActions);
    this.drawerEl.appendChild(header);

    const body = this.doc.createElement('div');
    body.className = 'sc-body';

    this.adBannerEl = this.doc.createElement('div');
    this.adBannerEl.className = 'sc-ad-banner';
    this.adBannerEl.hidden = true;
    this.adBannerEl.textContent =
      'Anúncio em reprodução · efeito pausado temporariamente';
    body.appendChild(this.adBannerEl);

    this.limitedBannerEl = this.doc.createElement('div');
    this.limitedBannerEl.className = 'sc-ad-banner';
    this.limitedBannerEl.hidden = true;
    this.limitedBannerEl.textContent = LIMITED_EFFECTS_NOTICE;
    body.appendChild(this.limitedBannerEl);

    // Abas principais da gaveta (D5 — Opcao A: Efeitos | Acoes)
    const drawerTabsEl = this.doc.createElement('div');
    drawerTabsEl.className = 'sc-drawer-tabs';
    drawerTabsEl.setAttribute('role', 'tablist');
    drawerTabsEl.setAttribute('aria-label', 'Seções da gaveta');

    for (const tab of DRAWER_TABS) {
      const tabBtn = this.doc.createElement('button');
      tabBtn.type = 'button';
      tabBtn.className = 'sc-drawer-tab';
      tabBtn.setAttribute('role', 'tab');
      tabBtn.dataset.drawerTab = tab.id;

      const labelSpan = this.doc.createElement('span');
      labelSpan.textContent = tab.label;
      tabBtn.appendChild(labelSpan);

      if (tab.id === 'actions') {
        const statusDot = this.doc.createElement('span');
        statusDot.className = 'sc-drawer-tab-dot';
        statusDot.dataset.actionsDot = 'true';
        statusDot.hidden = true;
        statusDot.setAttribute('aria-hidden', 'true');
        this.actionsTabDotEl = statusDot;
        tabBtn.appendChild(statusDot);
      }

      tabBtn.addEventListener('click', () => this.applyDrawerTab(tab.id));
      this.drawerTabs.set(tab.id, tabBtn);
      drawerTabsEl.appendChild(tabBtn);
    }
    body.appendChild(drawerTabsEl);

    const effectsPanel = this.doc.createElement('div');
    effectsPanel.className = 'sc-drawer-panel';
    effectsPanel.setAttribute('role', 'tabpanel');
    effectsPanel.dataset.drawerPanel = 'effects';
    this.effectsPanelEl = effectsPanel;

    const actionsPanel = this.doc.createElement('div');
    actionsPanel.className = 'sc-drawer-panel';
    actionsPanel.setAttribute('role', 'tabpanel');
    actionsPanel.dataset.drawerPanel = 'actions';
    actionsPanel.hidden = true;
    this.actionsPanelEl = actionsPanel;

    body.appendChild(effectsPanel);
    body.appendChild(actionsPanel);

    // Acoes rapidas: Lembrar nesta musica + Arquivo local
    const quickActions = this.doc.createElement('div');
    quickActions.className = 'sc-quick-actions';

    this.rememberBtn = this.doc.createElement('button');
    this.rememberBtn.type = 'button';
    this.rememberBtn.className = 'sc-btn';
    this.rememberBtn.setAttribute('aria-pressed', 'false');
    this.rememberBtn.textContent = 'Lembrar música';
    this.rememberBtn.addEventListener('click', () => this.callbacks.onToggleRemember());

    this.localStudioBtn = this.doc.createElement('button');
    this.localStudioBtn.type = 'button';
    this.localStudioBtn.className = 'sc-btn';
    this.localStudioBtn.textContent = 'Arquivo local';
    this.localStudioBtn.addEventListener('click', () => this.callbacks.onOpenLocalStudio());

    quickActions.appendChild(this.rememberBtn);
    quickActions.appendChild(this.localStudioBtn);

    if (this.callbacks.onDownloadToPlaylist) {
      const dlBtn = this.doc.createElement('button');
      dlBtn.type = 'button';
      dlBtn.className = 'sc-btn';
      dlBtn.style.gridColumn = '1 / -1';
      dlBtn.textContent = 'Baixar áudio p/ Minha Playlist';
      dlBtn.addEventListener('click', () => {
        const href = this.win.location?.href ?? '';
        this.callbacks.onDownloadToPlaylist?.(
          href,
          this.currentStatus?.trackTitle ?? null,
        );
      });
      this.downloadPlaylistBtn = dlBtn;
      quickActions.appendChild(dlBtn);
    }

    if (this.callbacks.onAddDownloadedToPlaylist) {
      const addBtn = this.doc.createElement('button');
      addBtn.type = 'button';
      addBtn.className = 'sc-btn sc-btn--playlist-add';
      addBtn.style.gridColumn = '1 / -1';
      addBtn.dataset.action = 'add-to-playlist';
      addBtn.textContent = 'Adicionar a uma playlist';
      addBtn.hidden = true;
      addBtn.addEventListener('click', () => {
        const href = this.win.location?.href ?? '';
        this.callbacks.onAddDownloadedToPlaylist?.(href);
      });
      this.addToPlaylistBtn = addBtn;
      quickActions.appendChild(addBtn);
    }

    if (this.callbacks.onSaveRadioQueue) {
      const saveRadioBtn = this.doc.createElement('button');
      saveRadioBtn.type = 'button';
      saveRadioBtn.className = 'sc-btn';
      saveRadioBtn.style.gridColumn = '1 / -1';
      saveRadioBtn.dataset.action = 'save-radio-queue';
      saveRadioBtn.textContent = 'Guardar esta rádio';
      saveRadioBtn.hidden = true;
      saveRadioBtn.addEventListener('click', () => {
        const result = this.callbacks.onSaveRadioQueue?.();
        if (this.saveRadioResetTimer !== null) {
          clearTimeout(this.saveRadioResetTimer);
        }
        if (result?.ok) {
          saveRadioBtn.textContent = `✓ Rádio guardada (${result.count})`;
        } else {
          saveRadioBtn.textContent =
            result?.message ?? 'Abra a fila no YT Music p/ guardar';
        }
        this.saveRadioResetTimer = setTimeout(() => {
          this.saveRadioResetTimer = null;
          if (!this.disposed && this.saveRadioBtn) {
            this.saveRadioBtn.textContent = 'Guardar esta rádio';
          }
        }, 3500);
      });
      this.saveRadioBtn = saveRadioBtn;
      quickActions.appendChild(saveRadioBtn);
    }

    actionsPanel.appendChild(quickActions);

    if (this.callbacks.onLoopChange && this.callbacks.onMarkLoopPoint) {
      this.buildLoopSection(actionsPanel);
    }

    if (this.callbacks.onStartSleepMinutes) {
      this.buildSleepSection(actionsPanel);
    }

    // Secao de presets + abas de categoria
    const presetsHead = this.doc.createElement('div');
    presetsHead.className = 'sc-section-head';

    const presetsTitle = this.doc.createElement('h3');
    presetsTitle.className = 'sc-section-title';
    presetsTitle.textContent = 'Presets rápidos';

    this.customBadgeEl = this.doc.createElement('span');
    this.customBadgeEl.className = 'sc-custom-pill';
    this.customBadgeEl.hidden = true;
    this.customBadgeEl.textContent = 'Personalizado';

    this.mixBadgeEl = this.doc.createElement('span');
    this.mixBadgeEl.className = 'sc-mix-pill';
    this.mixBadgeEl.dataset.mixBadge = 'true';
    this.mixBadgeEl.hidden = true;

    presetsHead.appendChild(presetsTitle);
    presetsHead.appendChild(this.customBadgeEl);
    presetsHead.appendChild(this.mixBadgeEl);
    effectsPanel.appendChild(presetsHead);

    const tabsEl = this.doc.createElement('div');
    tabsEl.className = 'sc-tabs';
    tabsEl.setAttribute('role', 'group');
    tabsEl.setAttribute('aria-label', 'Filtrar presets por estilo');

    for (const tab of CATEGORY_TABS) {
      const tabBtn = this.doc.createElement('button');
      tabBtn.type = 'button';
      tabBtn.className = tab.id === 'all' ? 'sc-tab sc-tab--active' : 'sc-tab';
      tabBtn.textContent = tab.label;
      tabBtn.setAttribute('aria-pressed', String(tab.id === 'all'));
      tabBtn.addEventListener('click', () => this.applyCategoryFilter(tab.id));
      this.categoryTabs.set(tab.id, tabBtn);
      tabsEl.appendChild(tabBtn);
    }
    effectsPanel.appendChild(tabsEl);

    this.presetGridEl = this.doc.createElement('div');
    this.presetGridEl.className = 'sc-preset-grid';

    for (const preset of OFFICIAL_PRESETS) {
      const cardBtn = this.doc.createElement('button');
      cardBtn.type = 'button';
      cardBtn.className = 'sc-preset-card';
      cardBtn.dataset.presetId = preset.id;
      cardBtn.title = preset.description;
      cardBtn.setAttribute('aria-pressed', 'false');

      const topRow = this.doc.createElement('div');
      topRow.className = 'sc-preset-top';

      const nameEl = this.doc.createElement('span');
      nameEl.className = 'sc-preset-name';
      nameEl.textContent = preset.shortLabel;

      const activeBadge = this.doc.createElement('span');
      activeBadge.className = 'sc-preset-badge';
      activeBadge.dataset.badge = 'active';
      activeBadge.hidden = true;
      activeBadge.textContent = 'Ativo';

      topRow.appendChild(nameEl);
      topRow.appendChild(activeBadge);

      const summaryEl = this.doc.createElement('span');
      summaryEl.className = 'sc-preset-summary';
      summaryEl.textContent = formatPresetSummary(preset);

      cardBtn.appendChild(topRow);
      cardBtn.appendChild(summaryEl);
      cardBtn.addEventListener('click', () =>
        this.callbacks.onSelectPreset(preset.id as OfficialPresetId),
      );

      this.presetButtons.set(preset.id as OfficialPresetId, cardBtn);
      this.presetGridEl.appendChild(cardBtn);
    }

    this.customCardBtn = this.doc.createElement('button');
    this.customCardBtn.type = 'button';
    this.customCardBtn.className = 'sc-preset-card';
    this.customCardBtn.dataset.customPreset = 'true';
    this.customCardBtn.title = 'Ativar ajuste manual livre nos controles abaixo';
    this.customCardBtn.setAttribute('aria-pressed', 'false');

    const customTopRow = this.doc.createElement('div');
    customTopRow.className = 'sc-preset-top';

    const customNameEl = this.doc.createElement('span');
    customNameEl.className = 'sc-preset-name';
    customNameEl.textContent = 'Personalizado';

    this.customCardBadgeEl = this.doc.createElement('span');
    this.customCardBadgeEl.className = 'sc-preset-badge';
    this.customCardBadgeEl.dataset.badge = 'active';
    this.customCardBadgeEl.hidden = true;
    this.customCardBadgeEl.textContent = 'Ativo';

    customTopRow.appendChild(customNameEl);
    customTopRow.appendChild(this.customCardBadgeEl);

    this.customCardSummaryEl = this.doc.createElement('span');
    this.customCardSummaryEl.className = 'sc-preset-summary';
    this.customCardSummaryEl.textContent = 'Ajuste manual livre';

    this.customCardBtn.appendChild(customTopRow);
    this.customCardBtn.appendChild(this.customCardSummaryEl);
    this.customCardBtn.addEventListener('click', () => {
      this.manualExpanded = true;
      this.manualPanelEl.hidden = false;
      this.manualToggleBtn.setAttribute('aria-expanded', 'true');
      this.callbacks.onManualChange({});
    });
    this.presetGridEl.appendChild(this.customCardBtn);

    effectsPanel.appendChild(this.presetGridEl);

    if (this.callbacks.onSelectAmbience) {
      this.buildMixRow(effectsPanel);
    }

    // Bloco "Seus salvos" (presets personalizados) logo acima do Ajuste fino
    if (this.callbacks.onApplyCustomPreset) {
      this.buildSavedPresetsSection(effectsPanel);
    }

    // Painel expansivel Ajuste fino (Manual)
    const manualBox = this.doc.createElement('section');
    manualBox.className = 'sc-manual-box';

    this.manualToggleBtn = this.doc.createElement('button');
    this.manualToggleBtn.type = 'button';
    this.manualToggleBtn.className = 'sc-manual-toggle';
    this.manualToggleBtn.setAttribute('aria-expanded', 'false');
    this.manualToggleBtn.setAttribute('aria-controls', 'sc-mobile-manual-panel');

    const manualTitle = this.doc.createElement('span');
    manualTitle.textContent = 'Ajuste fino (Manual)';

    this.manualMetaEl = this.doc.createElement('span');
    this.manualMetaEl.className = 'sc-manual-meta';
    this.manualMetaEl.textContent = '1.00x · Eco 0%';

    this.manualToggleBtn.appendChild(manualTitle);
    this.manualToggleBtn.appendChild(this.manualMetaEl);
    this.manualToggleBtn.addEventListener('click', () => {
      this.manualExpanded = !this.manualExpanded;
      this.manualPanelEl.hidden = !this.manualExpanded;
      this.manualToggleBtn.setAttribute('aria-expanded', String(this.manualExpanded));
    });

    this.manualPanelEl = this.doc.createElement('div');
    this.manualPanelEl.id = 'sc-mobile-manual-panel';
    this.manualPanelEl.className = 'sc-manual-panel';
    this.manualPanelEl.hidden = true;

    const speedControl = this.createRangeField(
      'sc-m-speed',
      'Velocidade',
      AUDIO_LIMITS.speed.min,
      AUDIO_LIMITS.speed.max,
      0.01,
      (val) => this.emitManualChange({ speed: val }),
    );
    this.speedInput = speedControl.input;
    this.speedValueEl = speedControl.valueEl;
    this.manualPanelEl.appendChild(speedControl.wrapper);

    const tapeRow = this.doc.createElement('label');
    tapeRow.className = 'sc-check-row';
    tapeRow.htmlFor = 'sc-m-tape';
    this.tapePitchCheckbox = this.doc.createElement('input');
    this.tapePitchCheckbox.id = 'sc-m-tape';
    this.tapePitchCheckbox.type = 'checkbox';
    this.tapePitchCheckbox.className = 'sc-checkbox';
    this.tapePitchCheckbox.addEventListener('change', () => {
      if (this.isSyncingUi) return;
      this.callbacks.onManualChange({ preservePitch: !this.tapePitchCheckbox.checked });
    });
    const tapeSpan = this.doc.createElement('span');
    tapeSpan.textContent = 'Tom acompanha velocidade (Efeito fita)';
    tapeRow.appendChild(this.tapePitchCheckbox);
    tapeRow.appendChild(tapeSpan);
    this.manualPanelEl.appendChild(tapeRow);

    const reverbRow = this.doc.createElement('div');
    reverbRow.className = 'sc-grid-2';

    const roomField = this.doc.createElement('div');
    roomField.className = 'sc-field';
    const roomLabel = this.doc.createElement('label');
    roomLabel.htmlFor = 'sc-m-room';
    roomLabel.className = 'sc-field-label';
    roomLabel.textContent = 'Ambiente (Reverb)';
    this.reverbSelect = this.doc.createElement('select');
    this.reverbSelect.id = 'sc-m-room';
    this.reverbSelect.className = 'sc-select';
    for (const room of REVERB_ROOM_TYPES) {
      const opt = this.doc.createElement('option');
      opt.value = room;
      opt.textContent = ROOM_MANUAL_LABELS[room];
      this.reverbSelect.appendChild(opt);
    }
    this.reverbSelect.addEventListener('change', () => {
      if (this.isSyncingUi) return;
      const room = this.reverbSelect.value as ReverbRoomType;
      if (room === 'none') {
        this.emitManualChange({ reverbRoom: 'none', reverbWet: 0 });
      } else {
        const currentWet = this.currentStatus?.settings.reverbWet ?? 0;
        this.emitManualChange({
          reverbRoom: room,
          reverbWet: currentWet > 0 ? currentWet : 0.25,
        });
      }
    });
    roomField.appendChild(roomLabel);
    roomField.appendChild(this.reverbSelect);

    const wetControl = this.createRangeField('sc-m-wet', 'Eco', 0, 80, 1, (val) =>
      this.emitManualChange({ reverbWet: val / 100 }),
    );
    this.reverbWetInput = wetControl.input;
    this.reverbWetValueEl = wetControl.valueEl;

    reverbRow.appendChild(roomField);
    reverbRow.appendChild(wetControl.wrapper);
    this.manualPanelEl.appendChild(reverbRow);

    const bassControl = this.createRangeField(
      'sc-m-bass',
      'Graves (Bass Boost)',
      AUDIO_LIMITS.bassBoostDb.min,
      AUDIO_LIMITS.bassBoostDb.max,
      0.5,
      (val) => this.emitManualChange({ bassBoostDb: val }),
    );
    this.bassInput = bassControl.input;
    this.bassValueEl = bassControl.valueEl;
    this.manualPanelEl.appendChild(bassControl.wrapper);

    const eqRow = this.doc.createElement('div');
    eqRow.className = 'sc-grid-2';

    const midControl = this.createRangeField(
      'sc-m-mid',
      'Médios',
      AUDIO_LIMITS.midGainDb.min,
      AUDIO_LIMITS.midGainDb.max,
      0.5,
      (val) => this.emitManualChange({ midGainDb: val }),
    );
    this.midInput = midControl.input;
    this.midValueEl = midControl.valueEl;

    const trebleControl = this.createRangeField(
      'sc-m-treble',
      'Agudos',
      AUDIO_LIMITS.trebleGainDb.min,
      AUDIO_LIMITS.trebleGainDb.max,
      0.5,
      (val) => this.emitManualChange({ trebleGainDb: val }),
    );
    this.trebleInput = trebleControl.input;
    this.trebleValueEl = trebleControl.valueEl;

    eqRow.appendChild(midControl.wrapper);
    eqRow.appendChild(trebleControl.wrapper);
    this.manualPanelEl.appendChild(eqRow);

    const lowPassControl = this.createRangeField(
      'sc-m-lowpass',
      'Anti-chiado / Abafamento (Low-Pass)',
      AUDIO_LIMITS.lowPassHz.min,
      AUDIO_LIMITS.lowPassHz.max,
      50,
      (val) => this.emitManualChange({ lowPassHz: val }),
    );
    this.lowPassInput = lowPassControl.input;
    this.lowPassValueEl = lowPassControl.valueEl;
    this.manualPanelEl.appendChild(lowPassControl.wrapper);

    const textureRow = this.doc.createElement('div');
    textureRow.className = 'sc-grid-2';

    const highPassControl = this.createRangeField(
      'sc-m-highpass',
      'Corte de graves',
      AUDIO_LIMITS.highPassHz.min,
      AUDIO_LIMITS.highPassHz.max,
      10,
      (val) => this.emitManualChange({ highPassHz: val }),
    );
    this.highPassInput = highPassControl.input;
    this.highPassValueEl = highPassControl.valueEl;

    const satControl = this.createRangeField(
      'sc-m-saturation',
      'Calor / Vinil',
      0,
      100,
      1,
      (val) => this.emitManualChange({ saturation: val / 100 }),
    );
    this.saturationInput = satControl.input;
    this.saturationValueEl = satControl.valueEl;

    textureRow.appendChild(highPassControl.wrapper);
    textureRow.appendChild(satControl.wrapper);
    this.manualPanelEl.appendChild(textureRow);

    const pan8dRow = this.doc.createElement('label');
    pan8dRow.className = 'sc-check-row';
    pan8dRow.htmlFor = 'sc-m-8d';
    this.pan8dCheckbox = this.doc.createElement('input');
    this.pan8dCheckbox.id = 'sc-m-8d';
    this.pan8dCheckbox.type = 'checkbox';
    this.pan8dCheckbox.className = 'sc-checkbox';
    this.pan8dCheckbox.addEventListener('change', () => {
      if (this.isSyncingUi) return;
      this.callbacks.onManualChange({ pan8dEnabled: this.pan8dCheckbox.checked });
    });
    const pan8dSpan = this.doc.createElement('span');
    pan8dSpan.textContent = 'Rotação 8D suave';
    pan8dRow.appendChild(this.pan8dCheckbox);
    pan8dRow.appendChild(pan8dSpan);
    this.manualPanelEl.appendChild(pan8dRow);

    const panRateControl = this.createRangeField(
      'sc-m-8d-rate',
      'Velocidade 8D',
      AUDIO_LIMITS.pan8dRateHz.min,
      AUDIO_LIMITS.pan8dRateHz.max,
      0.01,
      (val) => this.emitManualChange({ pan8dRateHz: val }),
    );
    this.pan8dRateContainer = panRateControl.wrapper;
    this.pan8dRateContainer.hidden = true;
    this.pan8dRateInput = panRateControl.input;
    this.pan8dRateValueEl = panRateControl.valueEl;
    this.manualPanelEl.appendChild(this.pan8dRateContainer);

    if (this.compatMode) {
      const compatMode = this.compatMode;
      const compatRow = this.doc.createElement('label');
      compatRow.className = 'sc-check-row';
      compatRow.htmlFor = 'sc-m-compat';

      const compatCheckbox = this.doc.createElement('input');
      compatCheckbox.id = 'sc-m-compat';
      compatCheckbox.type = 'checkbox';
      compatCheckbox.className = 'sc-checkbox';
      compatCheckbox.checked = compatMode.enabled;
      compatCheckbox.addEventListener('change', () => {
        compatMode.onToggle(compatCheckbox.checked);
      });

      const compatSpan = this.doc.createElement('span');
      compatSpan.textContent = 'Modo compatibilidade WebView (só Velocidade/Tom)';
      compatRow.appendChild(compatCheckbox);
      compatRow.appendChild(compatSpan);

      const compatHint = this.doc.createElement('p');
      compatHint.className = 'sc-field-hint';
      compatHint.textContent = 'Ative se algum vídeo ficar mudo.';

      this.manualPanelEl.appendChild(compatRow);
      this.manualPanelEl.appendChild(compatHint);
    }

    const resetRow = this.doc.createElement('div');
    resetRow.className = 'sc-manual-actions';
    this.resetBtn = this.doc.createElement('button');
    this.resetBtn.type = 'button';
    this.resetBtn.className = 'sc-btn';
    this.resetBtn.textContent = 'Restaurar padrão';
    this.resetBtn.addEventListener('click', () => this.callbacks.onReset());
    resetRow.appendChild(this.resetBtn);
    this.manualPanelEl.appendChild(resetRow);

    manualBox.appendChild(this.manualToggleBtn);
    manualBox.appendChild(this.manualPanelEl);
    effectsPanel.appendChild(manualBox);

    this.applyDrawerTab('effects');
    this.drawerEl.appendChild(body);

    const footer = this.doc.createElement('footer');
    footer.className = 'sc-footer';
    const dot = this.doc.createElement('span');
    dot.className = 'sc-footer-dot';
    dot.setAttribute('aria-hidden', 'true');
    const footerText = this.doc.createElement('span');
    footerText.textContent = 'Proteção de áudio ativa';
    footer.appendChild(dot);
    footer.appendChild(footerText);
    this.drawerEl.appendChild(footer);

    root.appendChild(this.triggerBtn);
    root.appendChild(this.backdropEl);
    root.appendChild(this.drawerEl);
  }

  private createRangeField(
    id: string,
    labelText: string,
    min: number,
    max: number,
    step: number,
    onValueChange: (val: number) => void,
  ): {
    wrapper: HTMLDivElement;
    input: HTMLInputElement;
    valueEl: HTMLSpanElement;
  } {
    const wrapper = this.doc.createElement('div');
    wrapper.className = 'sc-field';

    const row = this.doc.createElement('div');
    row.className = 'sc-field-row';

    const label = this.doc.createElement('label');
    label.htmlFor = id;
    label.className = 'sc-field-label';
    label.textContent = labelText;

    const valueEl = this.doc.createElement('span');
    valueEl.className = 'sc-field-value';

    row.appendChild(label);
    row.appendChild(valueEl);

    const input = this.doc.createElement('input');
    input.id = id;
    input.type = 'range';
    input.className = 'sc-range';
    input.min = String(min);
    input.max = String(max);
    input.step = String(step);
    input.addEventListener('input', () => {
      if (this.isSyncingUi) return;
      onValueChange(Number(input.value));
    });

    wrapper.appendChild(row);
    wrapper.appendChild(input);
    return { wrapper, input, valueEl };
  }
}
