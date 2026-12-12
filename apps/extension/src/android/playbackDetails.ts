/**
 * Etapa 10.8: dados da barrinha de tempo da notificação do app Android.
 *
 * O Android anda a barrinha sozinho a partir da posição e da velocidade, então só avisamos quando
 * algo muda de verdade (pausa, outra faixa, outra velocidade) ou quando a posição pula.
 */
export interface PlaybackDetails {
  readonly playing: boolean;
  readonly positionSeconds: number;
  /** 0 quando não há duração (ao vivo): sem barrinha. */
  readonly durationSeconds: number;
  readonly speed: number;
  readonly artist?: string | null;
  readonly artworkUrl?: string | null;
  readonly canNext?: boolean;
  readonly canPrevious?: boolean;
}

const JUMP_TOLERANCE_SECONDS = 1;

function finiteOr(value: number, fallback: number): number {
  return Number.isFinite(value) ? value : fallback;
}

export function createPlaybackDetailsReporter(
  send: (json: string) => void,
  now: () => number = () => performance.now(),
): { report(details: PlaybackDetails): void } {
  let lastKey = '';
  let lastPosition = 0;
  let lastAt = 0;
  let lastSpeed = 0;

  return {
    report(details) {
      const duration = Math.max(0, finiteOr(details.durationSeconds, 0));
      const position = Math.max(0, finiteOr(details.positionSeconds, 0));
      const speed = details.speed > 0 ? finiteOr(details.speed, 1) : 1;
      const rest = {
        playing: details.playing,
        durationMs: Math.round(duration * 1000),
        speed,
        artist: details.artist ?? '',
        artworkUrl: details.artworkUrl ?? '',
        canNext: details.canNext ?? false,
        canPrevious: details.canPrevious ?? false,
      };
      const key = JSON.stringify(rest);
      const at = now();
      const expected = lastPosition + ((at - lastAt) / 1000) * lastSpeed;
      if (key === lastKey && Math.abs(position - expected) <= JUMP_TOLERANCE_SECONDS) {
        return;
      }
      lastKey = key;
      lastPosition = position;
      lastAt = at;
      lastSpeed = details.playing ? speed : 0;
      send(JSON.stringify({ positionMs: Math.round(position * 1000), ...rest }));
    },
  };
}
