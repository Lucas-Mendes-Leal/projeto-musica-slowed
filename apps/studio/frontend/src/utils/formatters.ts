import type {
  CustomPresetFamily,
  PresetFamily,
  ReverbRoomType,
} from '@slowcore/audio-presets';
import type { JobStatus } from '../types/studio.js';

export const CUSTOM_FAMILY_LABELS: Record<CustomPresetFamily, string> = {
  slowed: 'Slowed',
  nightcore: 'Acelerados',
  atmospheric: 'Ambiente',
};

export const CUSTOM_FAMILY_BADGE_STYLES: Record<CustomPresetFamily, string> = {
  slowed: 'border-violet-400/40 bg-violet-500/15 text-violet-200',
  nightcore: 'border-cyan-400/40 bg-cyan-500/15 text-cyan-200',
  atmospheric: 'border-indigo-400/40 bg-indigo-500/15 text-indigo-200',
};

export const REVERB_LABELS_PT: Record<ReverbRoomType, string> = {
  none: 'Sem eco (seco)',
  room: 'Quarto (curto)',
  hall: 'Salão (amplo)',
  cathedral: 'Catedral (longo)',
  dream: 'Etéreo (espacial)',
};

export const STATUS_LABELS_PT: Record<JobStatus, string> = {
  pending: 'Na fila',
  running: 'Processando',
  completed: 'Pronto',
  failed: 'Falhou',
  cancelled: 'Cancelado',
};

export function formatSeconds(seconds: number | null | undefined): string {
  if (typeof seconds !== 'number' || !Number.isFinite(seconds) || seconds < 0) {
    return '--:--';
  }
  const whole = Math.floor(seconds);
  const mins = Math.floor(whole / 60);
  const secs = whole % 60;
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

export function getFamilyAccent(family: PresetFamily) {
  if (family === 'nightcore') {
    return {
      borderActive: 'border-cyan-400/70 bg-cyan-500/10',
      badge: 'bg-cyan-500/20 text-cyan-200 border-cyan-400/40',
      barFill: 'bg-cyan-400',
      buttonPrimary: 'bg-cyan-500 hover:bg-cyan-400 text-slate-950',
      textAccent: 'text-cyan-300',
    };
  }
  if (family === 'neutral') {
    return {
      borderActive: 'border-slate-400/70 bg-slate-500/15',
      badge: 'bg-slate-600/30 text-slate-200 border-slate-400/40',
      barFill: 'bg-slate-300',
      buttonPrimary: 'bg-violet-600 hover:bg-violet-500 text-white',
      textAccent: 'text-slate-200',
    };
  }
  return {
    borderActive: 'border-violet-400/80 bg-violet-500/15',
    badge: 'bg-violet-500/20 text-violet-200 border-violet-400/40',
    barFill: 'bg-violet-400',
    buttonPrimary: 'bg-violet-600 hover:bg-violet-500 text-white',
    textAccent: 'text-violet-300',
  };
}

export function basenameFromPath(fullPath: string | null | undefined): string {
  if (!fullPath) {
    return '';
  }
  const parts = fullPath.split(/[/\\]/);
  return parts[parts.length - 1] || fullPath;
}
