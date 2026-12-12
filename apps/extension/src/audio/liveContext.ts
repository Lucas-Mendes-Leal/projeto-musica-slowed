/**
 * Fila de som (em segundos) usada ao vivo no Android.
 *
 * O padrão do navegador ("interactive") prepara só ~5 ms por vez. No celular, o eco pesa e
 * qualquer atraso do processador vira chiado ou travada, principalmente no Slowed e no Bluetooth.
 * Com ~0,1 s o som sai um pouco depois da imagem, mas não falha (medido no moto g05).
 */
export const ANDROID_LATENCY_SECONDS = 0.1;

export function getLiveAudioContextOptions(
  userAgent: string = typeof navigator === 'undefined' ? '' : navigator.userAgent,
): AudioContextOptions {
  return /\bAndroid\b/i.test(userAgent) ? { latencyHint: ANDROID_LATENCY_SECONDS } : {};
}

/** AudioContext para ouvir ao vivo: fila maior no Android, padrão do navegador no PC. */
export function createLiveAudioContext(): AudioContext {
  return new AudioContext(getLiveAudioContextOptions());
}
