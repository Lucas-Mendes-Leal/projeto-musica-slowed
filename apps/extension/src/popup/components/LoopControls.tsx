import { useEffect, useId, useState } from 'react';
import { Flag, Repeat, Repeat1, X } from 'lucide-react';
import {
  applyTypedLoopTime,
  formatSectionPoint,
  type LoopPoint,
  type LoopState,
} from '../../shared/loopRange';

interface LoopControlsProps {
  readonly loop: LoopState;
  /** Duração da música (s), para manter o trecho dentro dela; `null` se ainda não se sabe. */
  readonly duration: number | null;
  readonly disabled?: boolean;
  /** Texto curto embaixo do título (ex.: por que está desativado). */
  readonly hint?: string | null;
  readonly onChange: (loop: LoopState) => void;
  readonly onMarkPoint: (point: LoopPoint) => void;
}

const ACTIVE_CLASSES = 'border-amber-400 bg-amber-500/15 text-amber-100';
const IDLE_CLASSES =
  'border-studio-border bg-studio-bg text-gray-200 hover:border-violet-500/60 hover:text-white';

/**
 * Fase 10 — bloco "Repetir": "Repetir música" e "Repetir trecho" (início/fim).
 * Usado no popup do PC e no Arquivo Local. Nunca chamar de "A-B": esse nome já é do
 * "Comparar A/B" (original × com efeito).
 */
export function LoopControls({
  loop,
  duration,
  disabled = false,
  hint = null,
  onChange,
  onMarkPoint,
}: LoopControlsProps) {
  const baseId = useId();
  const startId = `${baseId}-inicio`;
  const endId = `${baseId}-fim`;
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

  return (
    <section
      aria-labelledby={`${baseId}-titulo`}
      className="space-y-2.5 rounded-xl border border-studio-border bg-studio-card p-3"
    >
      <div>
        <h2 id={`${baseId}-titulo`} className="text-xs font-semibold text-gray-100">
          Repetir
        </h2>
        {hint && <p className="mt-0.5 text-[11px] text-gray-400">{hint}</p>}
      </div>

      <button
        type="button"
        disabled={disabled}
        aria-pressed={loop.repeatTrack}
        onClick={() => onChange({ ...loop, repeatTrack: !loop.repeatTrack })}
        className={`flex min-h-[44px] w-full items-center gap-2 rounded-xl border px-3 py-2 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 disabled:cursor-not-allowed disabled:opacity-45 ${
          loop.repeatTrack ? ACTIVE_CLASSES : IDLE_CLASSES
        }`}
      >
        <Repeat1 className="h-4 w-4 shrink-0" aria-hidden="true" />
        <span>Repetir música: {loop.repeatTrack ? 'Ligado' : 'Desligado'}</span>
      </button>

      <fieldset disabled={disabled} className="space-y-2 disabled:opacity-45">
        <legend className="text-[11px] font-medium text-gray-300">
          Trecho (ex.: do 0:10 ao 0:30)
        </legend>

        <div className="grid grid-cols-2 gap-2">
          <button
            type="button"
            onClick={() => onMarkPoint('start')}
            className={`inline-flex min-h-[44px] items-center justify-center gap-1.5 rounded-xl border px-2 py-2 text-xs font-medium transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 ${IDLE_CLASSES}`}
          >
            <Flag className="h-3.5 w-3.5 text-violet-300" aria-hidden="true" />
            <span>Marcar início</span>
          </button>
          <button
            type="button"
            onClick={() => onMarkPoint('end')}
            className={`inline-flex min-h-[44px] items-center justify-center gap-1.5 rounded-xl border px-2 py-2 text-xs font-medium transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 ${IDLE_CLASSES}`}
          >
            <Flag className="h-3.5 w-3.5 text-violet-300" aria-hidden="true" />
            <span>Marcar fim</span>
          </button>
        </div>

        <div className="grid grid-cols-2 gap-2">
          <label htmlFor={startId} className="block text-[11px] text-gray-400">
            Início
            <input
              id={startId}
              type="text"
              inputMode="decimal"
              placeholder="0:00"
              value={startDraft}
              onChange={(e) => setStartDraft(e.target.value)}
              onBlur={(e) => commitTyped('start', e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter') commitTyped('start', e.currentTarget.value);
              }}
              className="mt-1 block min-h-[40px] w-full rounded-lg border border-studio-border bg-studio-bg px-2 text-sm tabular-nums text-gray-100 placeholder:text-gray-600 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500"
            />
          </label>
          <label htmlFor={endId} className="block text-[11px] text-gray-400">
            Fim
            <input
              id={endId}
              type="text"
              inputMode="decimal"
              placeholder="0:30"
              value={endDraft}
              onChange={(e) => setEndDraft(e.target.value)}
              onBlur={(e) => commitTyped('end', e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter') commitTyped('end', e.currentTarget.value);
              }}
              className="mt-1 block min-h-[40px] w-full rounded-lg border border-studio-border bg-studio-bg px-2 text-sm tabular-nums text-gray-100 placeholder:text-gray-600 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500"
            />
          </label>
        </div>

        <div className="flex gap-2">
          <button
            type="button"
            disabled={!hasSection}
            aria-pressed={sectionOn}
            onClick={() => onChange({ ...loop, sectionActive: !sectionOn })}
            className={`inline-flex min-h-[44px] flex-1 items-center justify-center gap-1.5 rounded-xl border px-2 py-2 text-xs font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 disabled:cursor-not-allowed disabled:opacity-45 ${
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
            className={`inline-flex min-h-[44px] items-center justify-center gap-1 rounded-xl border px-3 py-2 text-xs font-medium transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500 disabled:cursor-not-allowed disabled:opacity-45 ${IDLE_CLASSES}`}
          >
            <X className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Limpar</span>
          </button>
        </div>
      </fieldset>
    </section>
  );
}

