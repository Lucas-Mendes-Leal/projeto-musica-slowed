import { useEffect, useId, useState } from 'react';
import { ChevronDown, Flag, Repeat, Repeat1, Timer, X } from 'lucide-react';
import {
  applyTypedLoopTime,
  formatSectionPoint,
  formatSectionSummary,
  type LoopPoint,
  type LoopState,
} from '../../shared/loopRange';

interface LoopControlsProps {
  readonly loop: LoopState;
  /** Duração da música (s), para manter o trecho dentro dela; `null` se ainda não se sabe. */
  readonly duration: number | null;
  readonly disabled?: boolean;
  /** Texto curto embaixo dos botões (ex.: por que está desativado). */
  readonly hint?: string | null;
  /** Mostra só o botão Trecho em largura total (usado dentro do menu Mais do Player mobile). */
  readonly sectionOnly?: boolean;
  readonly onChange: (loop: LoopState) => void;
  readonly onMarkPoint: (point: LoopPoint) => void;
}

const ACTIVE_CLASSES = 'border-amber-400 bg-amber-500/15 text-amber-100';
const IDLE_CLASSES =
  'border-studio-border bg-studio-card text-gray-200 hover:border-violet-500/60 hover:text-white';
const BUTTON_BASE =
  'inline-flex min-h-[44px] items-center gap-2 rounded-xl border px-3 py-1.5 text-left text-xs font-medium transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 disabled:cursor-not-allowed disabled:opacity-45';
const INPUT_CLASSES =
  'mt-1 block min-h-[40px] w-full rounded-lg border border-studio-border bg-studio-bg px-2 text-sm tabular-nums text-gray-100 placeholder:text-gray-600 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500';

/**
 * Fase 10 — "Repetir": uma linha com "Repetir música" (um toque liga/desliga) e "Trecho",
 * que abre as opções de início/fim só quando a pessoa quer. Fechado, ocupa uma linha.
 * Usado no popup do PC e no Arquivo Local. Nunca chamar de "A-B": esse nome já é do
 * "Comparar A/B" (original × com efeito).
 */
export function LoopControls({
  loop,
  duration,
  disabled = false,
  hint = null,
  sectionOnly = false,
  onChange,
  onMarkPoint,
}: LoopControlsProps) {
  const baseId = useId();
  const panelId = `${baseId}-trecho`;
  const startId = `${baseId}-inicio`;
  const endId = `${baseId}-fim`;
  const [open, setOpen] = useState(false);
  const [startDraft, setStartDraft] = useState(() => formatSectionPoint(loop, 'start'));
  const [endDraft, setEndDraft] = useState(() => formatSectionPoint(loop, 'end'));

  useEffect(() => {
    setStartDraft(formatSectionPoint(loop, 'start'));
    setEndDraft(formatSectionPoint(loop, 'end'));
  }, [loop.section?.start, loop.section?.end]);

  const hasSection = loop.section !== null;
  const sectionOn = hasSection && loop.sectionActive;

  function commitTyped(point: LoopPoint, text: string): void {
    const next = applyTypedLoopTime(loop, point, text, duration ?? undefined);
    if (next === null) {
      setStartDraft(formatSectionPoint(loop, 'start'));
      setEndDraft(formatSectionPoint(loop, 'end'));
      return;
    }
    onChange(next);
  }

  function timeInput(point: LoopPoint) {
    const isStart = point === 'start';
    return (
      <label htmlFor={isStart ? startId : endId} className="block text-[11px] text-gray-400">
        {isStart ? 'Início' : 'Fim'}
        <input
          id={isStart ? startId : endId}
          type="text"
          inputMode="decimal"
          placeholder={isStart ? '0:00' : '0:30'}
          value={isStart ? startDraft : endDraft}
          onChange={(e) => (isStart ? setStartDraft : setEndDraft)(e.target.value)}
          onBlur={(e) => commitTyped(point, e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter') commitTyped(point, e.currentTarget.value);
          }}
          className={INPUT_CLASSES}
        />
      </label>
    );
  }

  return (
    <section aria-label="Repetir" className="space-y-2">
      <div className={sectionOnly ? 'grid grid-cols-1 gap-2' : 'grid grid-cols-2 gap-2'}>
        {!sectionOnly && (
          <button
            type="button"
            disabled={disabled}
            aria-pressed={loop.repeatTrack}
            onClick={() => onChange({ ...loop, repeatTrack: !loop.repeatTrack })}
            className={`${BUTTON_BASE} ${loop.repeatTrack ? ACTIVE_CLASSES : IDLE_CLASSES}`}
          >
            <Repeat1 className="h-4 w-4 shrink-0" aria-hidden="true" />
            <span className="min-w-0 leading-tight">
              <span className="block font-semibold">Repetir música</span>
              <span className="block text-[10px] opacity-80">
                {loop.repeatTrack ? 'Ligado' : 'Desligado'}
              </span>
            </span>
          </button>
        )}

        <button
          type="button"
          disabled={disabled}
          aria-expanded={open}
          aria-controls={panelId}
          onClick={() => setOpen((value) => !value)}
          className={`${BUTTON_BASE} ${sectionOn ? ACTIVE_CLASSES : IDLE_CLASSES}`}
        >
          <Timer className="h-4 w-4 shrink-0" aria-hidden="true" />
          <span className="min-w-0 flex-1 leading-tight">
            <span className="block font-semibold">Trecho</span>
            <span className="block truncate text-[10px] tabular-nums opacity-80">
              {formatSectionSummary(loop)}
            </span>
          </span>
          <ChevronDown
            className={`h-3.5 w-3.5 shrink-0 transition-transform ${open ? 'rotate-180' : ''}`}
            aria-hidden="true"
          />
        </button>
      </div>

      {hint && <p className="text-[11px] text-gray-400">{hint}</p>}

      {open && (
        <fieldset
          id={panelId}
          disabled={disabled}
          className="space-y-2 rounded-xl border border-studio-border bg-studio-card p-2.5 disabled:opacity-45"
        >
          <legend className="sr-only">Trecho para repetir</legend>
          <div className="grid grid-cols-2 gap-2">
            {(['start', 'end'] as const).map((point) => (
              <button
                key={point}
                type="button"
                onClick={() => onMarkPoint(point)}
                className={`${BUTTON_BASE} justify-center ${IDLE_CLASSES}`}
              >
                <Flag className="h-3.5 w-3.5 text-violet-300" aria-hidden="true" />
                <span>{point === 'start' ? 'Marcar início' : 'Marcar fim'}</span>
              </button>
            ))}
          </div>

          <div className="grid grid-cols-2 gap-2">
            {timeInput('start')}
            {timeInput('end')}
          </div>

          <div className="flex gap-2">
            <button
              type="button"
              disabled={!hasSection}
              aria-pressed={sectionOn}
              onClick={() => onChange({ ...loop, sectionActive: !sectionOn })}
              className={`${BUTTON_BASE} flex-1 justify-center font-semibold ${
                sectionOn ? ACTIVE_CLASSES : IDLE_CLASSES
              }`}
            >
              <Repeat className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Repetir trecho: {sectionOn ? 'Ligado' : 'Desligado'}</span>
            </button>
            <button
              type="button"
              disabled={!hasSection}
              onClick={() => onChange({ ...loop, section: null, sectionActive: false })}
              className={`${BUTTON_BASE} justify-center ${IDLE_CLASSES}`}
            >
              <X className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Limpar</span>
            </button>
          </div>
        </fieldset>
      )}
    </section>
  );
}
