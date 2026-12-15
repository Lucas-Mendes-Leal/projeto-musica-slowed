import { Cpu } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { getAndroidBridge } from '../../android/androidBridge.js';
import { getPcBridgeStatus, pairWithPc, requestAiLyricsFromPc } from '../lyrics';

export interface PcAiLyricsRowProps {
  readonly trackKey: string;
  /** Letra sem tempo já salva (YouTube Music, Letras): a IA só sincroniza. */
  readonly plainLyricsToAlign: string | null;
  readonly onLyrics: (syncedLyrics: string, mode: 'aligned' | 'transcribed') => void;
  /** Linha separadora em cima (dentro da lista de alternativas). */
  readonly withDivider?: boolean;
}

/**
 * Etapa 15.4.2: "Gerar com IA no PC". Só aparece no APK. Na primeira vez pede o código
 * de 6 dígitos que a ponte mostra no PC; depois envia a música e recebe a letra com tempo.
 */
export function PcAiLyricsRow({
  trackKey,
  plainLyricsToAlign,
  onLyrics,
  withDivider = false,
}: PcAiLyricsRowProps) {
  const bridge = getAndroidBridge();
  const [status, setStatus] = useState(() => getPcBridgeStatus(bridge));
  const [showPair, setShowPair] = useState(false);
  const [code, setCode] = useState('');
  const [address, setAddress] = useState('');
  const [busy, setBusy] = useState<'pair' | 'generate' | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  if (!bridge || !status.available || !trackKey) return null;
  const activeBridge = bridge;
  const aligning = Boolean(plainLyricsToAlign?.trim());

  async function generate(): Promise<void> {
    setBusy('generate');
    setMessage(
      aligning
        ? 'Sincronizando no PC... pode levar 1 minuto.'
        : 'Gerando a letra no PC... pode levar 1 minuto.',
    );
    const result = await requestAiLyricsFromPc(activeBridge, trackKey, plainLyricsToAlign);
    setBusy(null);
    if (!result.ok || !result.syncedLyrics) {
      setMessage(result.error ?? 'O PC não conseguiu gerar a letra.');
      if (result.needsPairing) {
        setStatus(getPcBridgeStatus(activeBridge));
        setShowPair(true);
      }
      return;
    }
    setMessage(result.warnings?.length ? result.warnings.join(' ') : null);
    onLyrics(result.syncedLyrics, result.mode ?? 'transcribed');
  }

  async function handlePair(event: FormEvent): Promise<void> {
    event.preventDefault();
    if (code.replace(/\D/g, '').length !== 6) {
      setMessage('Digite os 6 números que aparecem no PC.');
      return;
    }
    setBusy('pair');
    setMessage('Procurando o PC na rede...');
    const paired = await pairWithPc(activeBridge, address, code);
    setBusy(null);
    if (!paired.ok) {
      setMessage(paired.error ?? 'Não deu para parear com o PC.');
      return;
    }
    setStatus(getPcBridgeStatus(activeBridge));
    setShowPair(false);
    setCode('');
    await generate();
  }

  return (
    <div className={withDivider ? 'space-y-2 border-t border-studio-border pt-2.5' : 'space-y-2'}>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-[11px] text-gray-400">
          {aligning
            ? 'A IA do Estúdio no PC marca o tempo de cada linha.'
            : 'Sem letra? A IA do Estúdio no PC escuta e escreve.'}
        </p>
        <button
          type="button"
          onClick={() => (status.paired ? void generate() : setShowPair((prev) => !prev))}
          disabled={busy !== null}
          className="inline-flex min-h-[36px] items-center gap-1 rounded-lg border border-studio-border bg-studio-bg px-2.5 text-xs font-medium text-gray-200 hover:border-cyan-400/60 hover:text-white disabled:opacity-50"
        >
          <Cpu className="h-3.5 w-3.5" aria-hidden="true" />
          <span>{aligning ? 'Sincronizar com IA no PC' : 'Gerar com IA no PC'}</span>
        </button>
      </div>

      {showPair && (
        <form onSubmit={(e) => void handlePair(e)} className="space-y-2 rounded-lg bg-studio-bg p-2.5">
          <p className="text-[11px] text-gray-300">
            No PC, abra o Estúdio com a ponte do celular ligada (mesmo Wi-Fi) e digite o código que
            aparece lá.
          </p>
          <div className="flex flex-wrap gap-2">
            <input
              type="text"
              inputMode="numeric"
              autoComplete="off"
              value={code}
              onChange={(e) => setCode(e.target.value.replace(/[^\d ]/g, '').slice(0, 7))}
              placeholder="Código (6 números)"
              aria-label="Código mostrado no PC"
              className="min-h-[38px] w-36 rounded-lg border border-studio-border bg-studio-card px-2.5 text-xs text-gray-100"
            />
            <input
              type="text"
              inputMode="decimal"
              autoComplete="off"
              value={address}
              onChange={(e) => setAddress(e.target.value.slice(0, 40))}
              placeholder="Endereço do PC (opcional)"
              aria-label="Endereço do PC na rede (opcional)"
              className="min-h-[38px] flex-1 rounded-lg border border-studio-border bg-studio-card px-2.5 text-xs text-gray-100"
            />
            <button
              type="submit"
              disabled={busy !== null}
              className="min-h-[38px] rounded-lg bg-violet-600 px-3 text-xs font-semibold text-white hover:bg-violet-500 disabled:opacity-50"
            >
              Parear
            </button>
          </div>
        </form>
      )}

      {message && (
        <p role="status" className="text-[11px] text-cyan-200">
          {message}
        </p>
      )}
    </div>
  );
}
