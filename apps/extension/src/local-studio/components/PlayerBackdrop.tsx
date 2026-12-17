import { useEffect, useMemo, useRef, useState, type CSSProperties } from 'react';
import { createBackdropLoop, shouldAnimateBackdrop } from '../playerVisual/backdropLoop';
import { DEFAULT_COVER_PALETTE, loadCoverPalette, type CoverPalette } from '../playerVisual/coverPalette';
import {
  loadPlayerVisualSettings,
  type PlayerBackgroundId,
} from '../playerVisual/playerVisualSettings';
import { useBackdropEnvironment } from '../playerVisual/useBackdropConditions';

export interface PlayerBackdropProps {
  readonly thumbnailUrl?: string | null;
  readonly isPlaying: boolean;
  /** Fundo fixo (testes); sem ele, vale o que está salvo no aparelho. */
  readonly background?: PlayerBackgroundId;
}

const STUDIO_BG = '#0E1016';
/**
 * Tamanho real da tela de desenho. Ela é esticada até a altura da tela do celular: a ampliação
 * já deixa tudo macio, sem `filter: blur` (que no moto g05 levou o processador de ~60% para ~175%,
 * porque o desfoque é refeito a cada quadro) e sem várias camadas grandes por cima uma da outra.
 */
const CANVAS_W = 72;
const CANVAS_H = 128;

function hexToRgba(hex: string, alpha: number): string {
  const n = parseInt(hex.slice(1), 16);
  return `rgba(${n >> 16},${(n >> 8) & 255},${n & 255},${alpha})`;
}

function blob(ctx: CanvasRenderingContext2D, x: number, y: number, radius: number, color: string, alpha: number) {
  const g = ctx.createRadialGradient(x, y, 0, x, y, radius);
  g.addColorStop(0, hexToRgba(color, alpha));
  g.addColorStop(1, hexToRgba(color, 0));
  ctx.fillStyle = g;
  ctx.fillRect(x - radius, y - radius, radius * 2, radius * 2);
}

/** Desenha o fundo de cores da capa no instante `t` (segundos). Exportado para testes. */
export function drawPaletteBackdrop(ctx: CanvasRenderingContext2D, colors: CoverPalette, t: number): void {
  const w = CANVAS_W;
  const h = CANVAS_H;
  ctx.globalCompositeOperation = 'source-over';
  ctx.fillStyle = STUDIO_BG;
  ctx.fillRect(0, 0, w, h);
  blob(ctx, w * 0.5, h * 0.12, w * 0.95, colors.base, 0.95);
  ctx.globalCompositeOperation = 'lighter';
  blob(ctx, w * (0.3 + 0.18 * Math.sin(t / 7)), h * (0.18 + 0.07 * Math.cos(t / 9)), w * 0.62, colors.accent, 0.42);
  blob(ctx, w * (0.74 + 0.15 * Math.cos(t / 8)), h * (0.36 + 0.07 * Math.sin(t / 10)), w * 0.5, colors.light, 0.22);
  blob(ctx, w * (0.55 + 0.22 * Math.sin(t / 13)), h * (0.05 + 0.04 * Math.cos(t / 11)), w * 0.45, colors.accent, 0.25);
  ctx.globalCompositeOperation = 'source-over';
  const fade = ctx.createLinearGradient(0, h * 0.42, 0, h);
  fade.addColorStop(0, hexToRgba(STUDIO_BG, 0));
  fade.addColorStop(1, STUDIO_BG);
  ctx.fillStyle = fade;
  ctx.fillRect(0, 0, w, h);
}

/**
 * Fase 17.2 — fundo do Player. Fica atrás de tudo, sem receber toques, e expõe as cores da capa
 * em variáveis CSS (`--pv-base`, `--pv-accent`, `--pv-light`) para os fundos das próximas etapas.
 *
 * - `classic`: o degradê roxo de antes, parado.
 * - `palette` (teste): manchas de luz nas cores da capa que derivam devagar, desenhadas numa tela
 *   minúscula pelo motor comum (quadros por segundo da escolha salva, com as pausas automáticas).
 */
export function PlayerBackdrop({ thumbnailUrl = null, isPlaying, background }: PlayerBackdropProps) {
  const [saved] = useState(() => loadPlayerVisualSettings());
  const mode = background ?? saved.background;
  const rootRef = useRef<HTMLDivElement | null>(null);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const timeRef = useRef(0);
  const [palette, setPalette] = useState<CoverPalette | null>(null);
  const environment = useBackdropEnvironment(rootRef);
  const colors = palette ?? DEFAULT_COVER_PALETTE;
  const colorsRef = useRef(colors);
  colorsRef.current = colors;

  useEffect(() => {
    if (mode === 'classic' || !thumbnailUrl) {
      setPalette(null);
      return undefined;
    }
    let cancelled = false;
    void loadCoverPalette(thumbnailUrl).then((result) => {
      if (!cancelled) setPalette(result);
    });
    return () => {
      cancelled = true;
    };
  }, [mode, thumbnailUrl]);

  const animated = mode === 'palette';
  const active = shouldAnimateBackdrop({ enabled: animated, playing: isPlaying, ...environment });

  const loop = useMemo(
    () =>
      createBackdropLoop(
        ({ elapsedMs }) => {
          timeRef.current = elapsedMs / 1000;
          const ctx = canvasRef.current?.getContext('2d');
          if (ctx) drawPaletteBackdrop(ctx, colorsRef.current, timeRef.current);
        },
        undefined,
        saved.maxFps,
      ),
    [saved.maxFps],
  );

  useEffect(() => () => loop.stop(), [loop]);

  useEffect(() => {
    loop.setActive(active);
    if (rootRef.current) rootRef.current.dataset.animating = active ? 'true' : 'false';
  }, [loop, active]);

  // parado (música pausada, capa nova): desenha um quadro fixo com as cores atuais
  useEffect(() => {
    if (!animated) return;
    const ctx = canvasRef.current?.getContext('2d');
    if (ctx) drawPaletteBackdrop(ctx, colors, timeRef.current);
  }, [animated, colors]);

  const style = {
    '--pv-base': colors.base,
    '--pv-accent': colors.accent,
    '--pv-light': colors.light,
  } as CSSProperties;

  return (
    <div
      ref={rootRef}
      aria-hidden="true"
      data-testid="player-backdrop"
      data-background={mode}
      data-palette={palette ? 'cover' : 'default'}
      data-animating="false"
      style={style}
      className="pointer-events-none absolute inset-0 -z-10 overflow-hidden bg-studio-bg"
    >
      {mode === 'classic' ? (
        <div className="absolute inset-0 bg-gradient-to-b from-violet-500/20 via-studio-bg to-studio-bg" />
      ) : (
        <canvas
          ref={canvasRef}
          width={CANVAS_W}
          height={CANVAS_H}
          className="absolute inset-x-0 top-0 h-[100vh] w-full"
        />
      )}
    </div>
  );
}
