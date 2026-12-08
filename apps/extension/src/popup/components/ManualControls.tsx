import { useState } from 'react';
import {
  AUDIO_LIMITS,
  REVERB_ROOM_TYPES,
  type AudioSettings,
  type ReverbRoomType,
} from '@slowcore/audio-presets';
import { ChevronDown, RotateCcw, SlidersHorizontal } from 'lucide-react';

interface ManualControlsProps {
  readonly settings: AudioSettings;
  readonly onChange: (patch: Partial<AudioSettings>) => void;
  readonly onReset: () => void;
  readonly defaultExpanded?: boolean;
  readonly expanded?: boolean;
  readonly onExpandedChange?: (expanded: boolean) => void;
}

const ROOM_LABELS: Record<ReverbRoomType, string> = {
  none: 'Desligado',
  room: 'Quarto',
  hall: 'Salão',
  cathedral: 'Catedral',
  dream: 'Etéreo',
};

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

export function ManualControls({
  settings,
  onChange,
  onReset,
  defaultExpanded = false,
  expanded: controlledExpanded,
  onExpandedChange,
}: ManualControlsProps) {
  const [internalExpanded, setInternalExpanded] = useState(defaultExpanded);
  const expanded = controlledExpanded ?? internalExpanded;

  function toggleExpanded(): void {
    const next = !expanded;
    if (onExpandedChange) {
      onExpandedChange(next);
    } else {
      setInternalExpanded(next);
    }
  }

  const reverbPercent = Math.round(settings.reverbWet * 100);
  const saturationPercent = Math.round(settings.saturation * 100);
  const tapePitchEnabled = !settings.preservePitch;

  function handleRoomChange(nextRoom: ReverbRoomType) {
    if (nextRoom === 'none') {
      onChange({ reverbRoom: 'none', reverbWet: 0 });
      return;
    }
    const nextWet = settings.reverbWet > 0 ? settings.reverbWet : 0.25;
    onChange({ reverbRoom: nextRoom, reverbWet: nextWet });
  }

  return (
    <section className="overflow-hidden rounded-xl border border-studio-border bg-studio-card">
      <button
        type="button"
        onClick={toggleExpanded}
        aria-expanded={expanded}
        aria-controls="manual-controls-panel"
        className="flex w-full items-center justify-between gap-2 px-3 py-2.5 text-left transition hover:bg-[#1C212E] focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-violet-500"
      >
        <div className="flex items-center gap-2">
          <SlidersHorizontal
            className="h-3.5 w-3.5 text-violet-300"
            aria-hidden="true"
          />
          <span className="text-xs font-semibold text-gray-100">
            Ajuste fino (Manual)
          </span>
        </div>
        <div className="flex items-center gap-2">
          <span className="text-[11px] text-gray-400">
            {settings.speed.toFixed(2)}x · Eco {reverbPercent}%
          </span>
          <ChevronDown
            className={`h-4 w-4 text-gray-400 transition-transform ${
              expanded ? 'rotate-180' : ''
            }`}
            aria-hidden="true"
          />
        </div>
      </button>

      {expanded && (
        <div
          id="manual-controls-panel"
          className="space-y-3 border-t border-studio-border px-3 py-3 text-xs"
        >
          {/* Velocidade */}
          <div>
            <div className="mb-1 flex items-center justify-between">
              <label htmlFor="manual-speed" className="font-medium text-gray-200">
                Velocidade
              </label>
              <span className="font-mono text-[11px] text-violet-200">
                {settings.speed.toFixed(2)}x
              </span>
            </div>
            <input
              id="manual-speed"
              type="range"
              min={AUDIO_LIMITS.speed.min}
              max={AUDIO_LIMITS.speed.max}
              step={0.01}
              value={settings.speed}
              onChange={(e) => onChange({ speed: Number(e.target.value) })}
              className="studio-range"
            />
          </div>

          {/* Tom acompanha velocidade */}
          <div className="rounded-lg border border-studio-border/80 bg-studio-bg/60 p-2">
            <label
              htmlFor="manual-tape-pitch"
              className="flex cursor-pointer items-center gap-2 font-medium text-gray-200"
            >
              <input
                id="manual-tape-pitch"
                type="checkbox"
                checked={tapePitchEnabled}
                onChange={(e) => onChange({ preservePitch: !e.target.checked })}
                className="h-3.5 w-3.5 rounded border-gray-600 bg-studio-bg text-violet-500 focus:ring-violet-500"
              />
              <span>Tom acompanha velocidade (Efeito fita)</span>
            </label>
            <p className="mt-1 pl-5 text-[11px] text-gray-400">
              Desacelerar deixa a voz mais grave; acelerar deixa mais fina.
            </p>
          </div>

          {/* Ambiente e intensidade do eco */}
          <div className="grid grid-cols-2 gap-2.5">
            <div>
              <label
                htmlFor="manual-reverb-room"
                className="mb-1 block font-medium text-gray-200"
              >
                Ambiente do eco (Reverb)
              </label>
              <select
                id="manual-reverb-room"
                value={settings.reverbRoom}
                onChange={(e) => handleRoomChange(e.target.value as ReverbRoomType)}
                className="w-full rounded-lg border border-studio-border bg-studio-bg px-2 py-1.5 text-xs text-gray-100 focus:border-violet-500 focus:outline-none focus:ring-1 focus:ring-violet-500"
              >
                {REVERB_ROOM_TYPES.map((room) => (
                  <option key={room} value={room}>
                    {ROOM_LABELS[room]}
                  </option>
                ))}
              </select>
            </div>

            <div>
              <div className="mb-1 flex items-center justify-between">
                <label htmlFor="manual-reverb-wet" className="font-medium text-gray-200">
                  Intensidade do eco
                </label>
                <span className="font-mono text-[11px] text-violet-200">
                  {reverbPercent}%
                </span>
              </div>
              <input
                id="manual-reverb-wet"
                type="range"
                min={0}
                max={80}
                step={1}
                disabled={settings.reverbRoom === 'none'}
                value={reverbPercent}
                onChange={(e) =>
                  onChange({ reverbWet: Number(e.target.value) / 100 })
                }
                className="studio-range mt-1.5"
              />
            </div>
          </div>

          {/* Equalizador 3 bandas */}
          <div className="space-y-2.5 border-t border-studio-border/60 pt-2.5">
            <div>
              <div className="mb-1 flex items-center justify-between">
                <label htmlFor="manual-bass" className="font-medium text-gray-200">
                  Graves (Bass Boost)
                </label>
                <span className="font-mono text-[11px] text-violet-200">
                  {formatDb(settings.bassBoostDb)}
                </span>
              </div>
              <input
                id="manual-bass"
                type="range"
                min={AUDIO_LIMITS.bassBoostDb.min}
                max={AUDIO_LIMITS.bassBoostDb.max}
                step={0.5}
                value={settings.bassBoostDb}
                onChange={(e) => onChange({ bassBoostDb: Number(e.target.value) })}
                className="studio-range"
              />
            </div>

            <div className="grid grid-cols-2 gap-2.5">
              <div>
                <div className="mb-1 flex items-center justify-between">
                  <label htmlFor="manual-mid" className="font-medium text-gray-200">
                    Médios
                  </label>
                  <span className="font-mono text-[11px] text-gray-300">
                    {formatDb(settings.midGainDb)}
                  </span>
                </div>
                <input
                  id="manual-mid"
                  type="range"
                  min={AUDIO_LIMITS.midGainDb.min}
                  max={AUDIO_LIMITS.midGainDb.max}
                  step={0.5}
                  value={settings.midGainDb}
                  onChange={(e) => onChange({ midGainDb: Number(e.target.value) })}
                  className="studio-range"
                />
              </div>

              <div>
                <div className="mb-1 flex items-center justify-between">
                  <label htmlFor="manual-treble" className="font-medium text-gray-200">
                    Agudos
                  </label>
                  <span className="font-mono text-[11px] text-gray-300">
                    {formatDb(settings.trebleGainDb)}
                  </span>
                </div>
                <input
                  id="manual-treble"
                  type="range"
                  min={AUDIO_LIMITS.trebleGainDb.min}
                  max={AUDIO_LIMITS.trebleGainDb.max}
                  step={0.5}
                  value={settings.trebleGainDb}
                  onChange={(e) => onChange({ trebleGainDb: Number(e.target.value) })}
                  className="studio-range"
                />
              </div>
            </div>
          </div>

          {/* Filtros e textura analogica */}
          <div className="space-y-2.5 border-t border-studio-border/60 pt-2.5">
            <div>
              <div className="mb-1 flex items-center justify-between">
                <label htmlFor="manual-lowpass" className="font-medium text-gray-200">
                  Filtro anti-chiado / Abafamento (Low-Pass)
                </label>
                <span className="font-mono text-[11px] text-cyan-200">
                  {formatFrequency(settings.lowPassHz)}
                </span>
              </div>
              <input
                id="manual-lowpass"
                type="range"
                min={AUDIO_LIMITS.lowPassHz.min}
                max={AUDIO_LIMITS.lowPassHz.max}
                step={50}
                value={settings.lowPassHz}
                onChange={(e) => onChange({ lowPassHz: Number(e.target.value) })}
                className="studio-range"
              />
            </div>

            <div className="grid grid-cols-2 gap-2.5">
              <div>
                <div className="mb-1 flex items-center justify-between">
                  <label htmlFor="manual-highpass" className="font-medium text-gray-200">
                    Corte de graves
                  </label>
                  <span className="font-mono text-[11px] text-gray-300">
                    {formatFrequency(settings.highPassHz)}
                  </span>
                </div>
                <input
                  id="manual-highpass"
                  type="range"
                  min={AUDIO_LIMITS.highPassHz.min}
                  max={AUDIO_LIMITS.highPassHz.max}
                  step={10}
                  value={settings.highPassHz}
                  onChange={(e) => onChange({ highPassHz: Number(e.target.value) })}
                  className="studio-range"
                />
              </div>

              <div>
                <div className="mb-1 flex items-center justify-between">
                  <label htmlFor="manual-saturation" className="font-medium text-gray-200">
                    Calor / Vinil
                  </label>
                  <span className="font-mono text-[11px] text-amber-200">
                    {saturationPercent}%
                  </span>
                </div>
                <input
                  id="manual-saturation"
                  type="range"
                  min={0}
                  max={100}
                  step={1}
                  value={saturationPercent}
                  onChange={(e) =>
                    onChange({ saturation: Number(e.target.value) / 100 })
                  }
                  className="studio-range"
                />
              </div>
            </div>
          </div>

          {/* Rotacao 8D */}
          <div className="space-y-2 border-t border-studio-border/60 pt-2.5">
            <label
              htmlFor="manual-8d-toggle"
              className="flex cursor-pointer items-center gap-2 font-medium text-gray-200"
            >
              <input
                id="manual-8d-toggle"
                type="checkbox"
                checked={settings.pan8dEnabled}
                onChange={(e) => onChange({ pan8dEnabled: e.target.checked })}
                className="h-3.5 w-3.5 rounded border-gray-600 bg-studio-bg text-indigo-500 focus:ring-indigo-500"
              />
              <span>Rotação 8D suave</span>
            </label>

            {settings.pan8dEnabled && (
              <div>
                <div className="mb-1 flex items-center justify-between">
                  <label htmlFor="manual-8d-rate" className="text-[11px] text-gray-300">
                    Velocidade da rotação 8D
                  </label>
                  <span className="font-mono text-[11px] text-indigo-200">
                    {settings.pan8dRateHz.toFixed(2)} Hz
                  </span>
                </div>
                <input
                  id="manual-8d-rate"
                  type="range"
                  min={AUDIO_LIMITS.pan8dRateHz.min}
                  max={AUDIO_LIMITS.pan8dRateHz.max}
                  step={0.01}
                  value={settings.pan8dRateHz}
                  onChange={(e) => onChange({ pan8dRateHz: Number(e.target.value) })}
                  className="studio-range"
                />
              </div>
            )}
          </div>

          {/* Restaurar padrao */}
          <div className="flex justify-end pt-1">
            <button
              type="button"
              onClick={onReset}
              className="inline-flex items-center gap-1.5 rounded-lg border border-studio-border bg-studio-bg px-2.5 py-1.5 text-[11px] font-medium text-gray-300 transition hover:border-gray-500 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500"
            >
              <RotateCcw className="h-3 w-3" aria-hidden="true" />
              <span>Restaurar padrão</span>
            </button>
          </div>
        </div>
      )}
    </section>
  );
}
