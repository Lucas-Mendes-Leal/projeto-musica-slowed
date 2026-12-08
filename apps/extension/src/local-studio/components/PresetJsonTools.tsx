import { useRef, useState, type ChangeEvent } from 'react';
import {
  PresetValidationError,
  serializePresetJson,
  type CustomPreset,
} from '@slowcore/audio-presets';
import { Download, Upload } from 'lucide-react';
import { saveJsonWithFallback } from '../../android/androidBridge';
import {
  isErrorResponse,
  isStateAndTabResponse,
  type PopupBridge,
} from '../../popup/api';

interface PresetJsonToolsProps {
  readonly bridge: PopupBridge;
  readonly onCustomPresetsChange?: (presets: CustomPreset[]) => void;
}

export function PresetJsonTools({
  bridge,
  onCustomPresetsChange,
}: PresetJsonToolsProps) {
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const [feedback, setFeedback] = useState<{
    readonly kind: 'ok' | 'error';
    readonly text: string;
  } | null>(null);

  async function handleExportPresets() {
    setFeedback(null);
    try {
      const response = await bridge.send({ type: 'GET_STATE' });
      if (isErrorResponse(response)) {
        setFeedback({ kind: 'error', text: response.error });
        return;
      }
      if (!isStateAndTabResponse(response)) {
        return;
      }
      if (response.state.customPresets.length === 0) {
        setFeedback({
          kind: 'error',
          text: 'Você ainda não salvou nenhum preset personalizado no Popup.',
        });
        return;
      }

      const json = serializePresetJson(response.state.customPresets);
      saveJsonWithFallback(json, 'slowcore-presets.json', (rawText, outName) => {
        const blob = new Blob([rawText], { type: 'application/json' });
        const url = URL.createObjectURL(blob);
        const anchor = document.createElement('a');
        anchor.href = url;
        anchor.download = outName;
        document.body.appendChild(anchor);
        anchor.click();
        anchor.remove();
        setTimeout(() => URL.revokeObjectURL(url), 1000);
      });

      setFeedback({
        kind: 'ok',
        text: `${response.state.customPresets.length} preset(s) exportado(s) em JSON.`,
      });
    } catch {
      setFeedback({
        kind: 'error',
        text: 'Não foi possível exportar seus presets agora.',
      });
    }
  }

  async function handleImportChange(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;

    setFeedback(null);
    try {
      const rawJson = await file.text();
      const response = await bridge.send({
        type: 'IMPORT_CUSTOM_PRESETS',
        rawJson,
      });

      if (isErrorResponse(response)) {
        setFeedback({ kind: 'error', text: response.error });
        return;
      }
      if ('importedCount' in response) {
        onCustomPresetsChange?.(response.state.customPresets);
        setFeedback({
          kind: 'ok',
          text: `${response.importedCount} preset(s) importado(s) para sua biblioteca.`,
        });
      }
    } catch (error) {
      setFeedback({
        kind: 'error',
        text:
          error instanceof PresetValidationError
            ? error.message
            : 'Arquivo JSON de presets inválido.',
      });
    }
  }

  return (
    <div className="flex flex-col items-start gap-1.5 sm:items-end">
      <div className="flex flex-wrap items-center gap-2">
        <button
          type="button"
          onClick={() => void handleExportPresets()}
          className="inline-flex items-center gap-1.5 rounded-lg border border-studio-border bg-studio-bg px-3 py-1.5 text-xs font-medium text-gray-200 transition hover:border-violet-500/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-500"
        >
          <Download className="h-3.5 w-3.5 text-violet-300" aria-hidden="true" />
          <span>Exportar JSON</span>
        </button>

        <button
          type="button"
          onClick={() => fileInputRef.current?.click()}
          className="inline-flex items-center gap-1.5 rounded-lg border border-studio-border bg-studio-bg px-3 py-1.5 text-xs font-medium text-gray-200 transition hover:border-cyan-400/60 hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400"
        >
          <Upload className="h-3.5 w-3.5 text-cyan-300" aria-hidden="true" />
          <span>Importar JSON</span>
        </button>

        <input
          ref={fileInputRef}
          type="file"
          accept=".json,application/json"
          onChange={(e) => void handleImportChange(e)}
          className="hidden"
          aria-label="Importar arquivo JSON de presets"
        />
      </div>

      {feedback && (
        <p
          role={feedback.kind === 'error' ? 'alert' : 'status'}
          className={`text-xs ${
            feedback.kind === 'error' ? 'text-rose-300' : 'text-emerald-300'
          }`}
        >
          {feedback.text}
        </p>
      )}
    </div>
  );
}
