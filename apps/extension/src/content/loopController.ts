import {
  EMPTY_LOOP_STATE,
  applyLoopPoint,
  isOutsideSection,
  normalizeSection,
  sanitizeLoopState,
  shouldJumpToSectionStart,
  type LoopPoint,
  type LoopSection,
  type LoopState,
} from '../shared/loopRange.js';

export interface MediaLoopControllerOptions {
  /** De quanto em quanto tempo conferir o fim do trecho (ms). O `timeupdate` sozinho atrasa ~250 ms. */
  readonly checkIntervalMs?: number;
}

export interface LoopPlaybackSnapshot {
  readonly currentTime: number;
  readonly duration: number | null;
}

/**
 * Repetindo, a música volta um pouco antes do fim do vídeo e nunca chega ao fim de verdade:
 * numa playlist o YouTube / YouTube Music pula para a próxima ao chegar no fim, mesmo com
 * `loop` ligado. 0,4 s dá folga para a conferida a cada 50 ms, mesmo em velocidade rápida.
 */
export const END_OF_MEDIA_GUARD_SECONDS = 0.4;

/** Ligar "Repetir música" com o vídeo acabado (ou a menos disso do fim) recomeça na hora. */
const RESTART_WHEN_TURNED_ON_WITHIN_SECONDS = 1;

const DEFAULT_CHECK_INTERVAL_MS = 50;

/**
 * Fase 10.1 — "Repetir música" e "Repetir trecho" no `<video>` do YouTube / YouTube Music.
 *
 * - Repetir música: `element.loop = true` (o mesmo do "Repetir" do menu do YouTube), o que também
 *   impede o autoplay de pular para o próximo vídeo. Reserva: no `ended`, volta a 0:00 e toca.
 * - Repetir trecho: chegando no fim do trecho, volta ao início dele.
 * - Durante anúncio nada disso age, e o `loop` original do elemento é devolvido.
 */
export class MediaLoopController {
  private readonly checkIntervalMs: number;
  private element: HTMLMediaElement | null = null;
  private state: LoopState = EMPTY_LOOP_STATE;
  private adPlaying = false;
  /** Valor de `loop` antes de mexermos; `null` = ainda não mexemos neste elemento. */
  private originalLoop: boolean | null = null;
  private timer: ReturnType<typeof setInterval> | null = null;
  private disposed = false;

  private readonly onPlay = () => {
    this.startTimerIfNeeded();
  };

  private readonly onPause = () => {
    this.stopTimer();
  };

  private readonly onEnded = () => {
    this.stopTimer();
    if (this.disposed || this.adPlaying || !this.element) return;
    if (this.isSectionEngaged() && this.state.section) {
      this.restartAt(this.state.section.start);
    } else if (this.state.repeatTrack) {
      this.restartAt(0);
    }
  };

  private readonly onTimeCheck = () => {
    this.checkSection();
  };

  constructor(options: MediaLoopControllerOptions = {}) {
    this.checkIntervalMs = options.checkIntervalMs ?? DEFAULT_CHECK_INTERVAL_MS;
  }

  attachTarget(element: HTMLMediaElement | null): void {
    if (this.disposed || this.element === element) {
      return;
    }
    this.releaseElement();
    this.element = element;
    if (element) {
      element.addEventListener('play', this.onPlay);
      element.addEventListener('playing', this.onPlay);
      element.addEventListener('pause', this.onPause);
      element.addEventListener('ended', this.onEnded);
      element.addEventListener('timeupdate', this.onTimeCheck);
      element.addEventListener('seeked', this.onTimeCheck);
      this.syncElement();
      this.startTimerIfNeeded();
    }
  }

  /** Troca o estado de repetição inteiro (vindo do popup, da gaveta ou do "Lembrar música"). */
  setLoop(raw: unknown): LoopState {
    if (this.disposed) {
      return this.state;
    }
    const previous = this.state;
    const wasEnded = this.element?.ended === true;
    let next = sanitizeLoopState(raw);
    if (next.section) {
      const section = normalizeSection(next.section.start, next.section.end, this.readDuration() ?? undefined);
      next = section
        ? { ...next, section }
        : { ...next, section: null, sectionActive: false };
    }
    this.state = next;
    this.syncElement();

    const justActivated =
      next.sectionActive && next.section !== null && !(previous.sectionActive && previous.section);
    const sectionMoved =
      next.sectionActive &&
      next.section !== null &&
      (previous.section?.start !== next.section.start || previous.section?.end !== next.section.end);
    if ((justActivated || sectionMoved) && next.section && !this.adPlaying) {
      const time = this.readCurrentTime();
      if (wasEnded) {
        this.restartAt(next.section.start);
      } else if (time !== null && isOutsideSection(time, next.section)) {
        this.seekTo(next.section.start);
      }
    } else if (
      next.repeatTrack &&
      !previous.repeatTrack &&
      !this.isSectionEngaged() &&
      !this.adPlaying &&
      (wasEnded || this.isNearMediaEnd(RESTART_WHEN_TURNED_ON_WITHIN_SECONDS))
    ) {
      // o vídeo já tinha acabado: liga e já recomeça
      this.restartAt(0);
    }
    this.startTimerIfNeeded();
    return this.state;
  }

  /** "Marcar início" / "Marcar fim": usa o tempo atual do vídeo. */
  markPoint(point: LoopPoint): LoopState {
    const time = this.readCurrentTime();
    if (this.disposed || time === null) {
      return this.state;
    }
    const next = applyLoopPoint(this.state, point, time, this.readDuration() ?? undefined);
    return this.setLoop(next);
  }

  setAdPlaying(adPlaying: boolean): void {
    if (this.adPlaying === adPlaying) {
      return;
    }
    this.adPlaying = adPlaying;
    this.syncElement();
    if (adPlaying) {
      this.stopTimer();
    } else {
      this.startTimerIfNeeded();
    }
  }

  getState(): LoopState {
    return this.state;
  }

  /** Tempo atual e duração, para os campos de início/fim da interface. */
  getPlayback(): LoopPlaybackSnapshot | null {
    const currentTime = this.readCurrentTime();
    if (currentTime === null) {
      return null;
    }
    return { currentTime, duration: this.readDuration() };
  }

  dispose(): void {
    if (this.disposed) return;
    this.releaseElement();
    this.element = null;
    this.disposed = true;
  }

  private isSectionEngaged(): boolean {
    return this.state.sectionActive && this.state.section !== null;
  }

  private wantsElementLoop(): boolean {
    return !this.adPlaying && (this.state.repeatTrack || this.isSectionEngaged());
  }

  private syncElement(): void {
    const element = this.element;
    if (!element) return;
    if (this.wantsElementLoop()) {
      if (this.originalLoop === null) {
        this.originalLoop = element.loop === true;
      }
      element.loop = true;
    } else if (this.originalLoop !== null) {
      element.loop = this.originalLoop;
      this.originalLoop = null;
    }
  }

  private releaseElement(): void {
    this.stopTimer();
    const element = this.element;
    if (!element) return;
    element.removeEventListener('play', this.onPlay);
    element.removeEventListener('playing', this.onPlay);
    element.removeEventListener('pause', this.onPause);
    element.removeEventListener('ended', this.onEnded);
    element.removeEventListener('timeupdate', this.onTimeCheck);
    element.removeEventListener('seeked', this.onTimeCheck);
    if (this.originalLoop !== null) {
      element.loop = this.originalLoop;
      this.originalLoop = null;
    }
  }

  private startTimerIfNeeded(): void {
    if (
      this.disposed ||
      this.timer !== null ||
      this.adPlaying ||
      !this.element ||
      this.element.paused === true ||
      !(this.isSectionEngaged() || this.state.repeatTrack)
    ) {
      return;
    }
    this.timer = setInterval(this.onTimeCheck, this.checkIntervalMs);
  }

  private stopTimer(): void {
    if (this.timer !== null) {
      clearInterval(this.timer);
      this.timer = null;
    }
  }

  private checkSection(): void {
    if (this.disposed || this.adPlaying) {
      this.stopTimer();
      return;
    }
    if (this.isSectionEngaged()) {
      const section = this.effectiveSection();
      const time = this.readCurrentTime();
      if (section && time !== null && shouldJumpToSectionStart(time, section)) {
        this.seekTo(section.start);
      }
      return;
    }
    if (this.state.repeatTrack) {
      // volta antes do fim: assim a playlist do YouTube não pula para a próxima
      if (this.isNearMediaEnd(END_OF_MEDIA_GUARD_SECONDS)) {
        this.seekTo(0);
      }
      return;
    }
    this.stopTimer();
  }

  private isNearMediaEnd(withinSeconds: number): boolean {
    const time = this.readCurrentTime();
    const duration = this.readDuration();
    return time !== null && duration !== null && time >= duration - withinSeconds;
  }

  /** O trecho que vale na prática: perto do fim do vídeo, volta um tiquinho antes. */
  private effectiveSection(): LoopSection | null {
    const section = this.state.section;
    if (!section) return null;
    const duration = this.readDuration();
    if (duration === null) return section;
    const limit = duration - END_OF_MEDIA_GUARD_SECONDS;
    if (section.end <= limit || limit <= section.start) return section;
    return { start: section.start, end: limit };
  }

  private restartAt(time: number): void {
    this.seekTo(time);
    const element = this.element;
    if (element && typeof element.play === 'function') {
      void Promise.resolve(element.play()).catch(() => undefined);
    }
  }

  private seekTo(time: number): void {
    const element = this.element;
    if (!element) return;
    try {
      element.currentTime = time;
    } catch {
      // vídeo ainda sem dados: tenta de novo na próxima conferida
    }
  }

  private readCurrentTime(): number | null {
    const value = this.element?.currentTime;
    return typeof value === 'number' && Number.isFinite(value) ? value : null;
  }

  private readDuration(): number | null {
    const value = this.element?.duration;
    return typeof value === 'number' && Number.isFinite(value) && value > 0 ? value : null;
  }
}
