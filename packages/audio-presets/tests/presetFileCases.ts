import { parsePresetJson, serializePresetJson, type CustomPreset } from '../src/index.js';
import { buildClampCases } from './clampCases.js';

/**
 * Fase 18 (N5.3d): arquivos de presets como a extensão grava e o que `parsePresetJson` responde a cada um, para o app
 * nativo conferir (`PresetFileTest`).
 */
export function buildPresetFileCases() {
  const outputs = buildClampCases().map((c) => c.output);
  const presets: CustomPreset[] = outputs.slice(0, 6).map((settings, i) => ({
    id: `custom-${i}`,
    name: ['Meu lento', 'Rápido "2"', 'Água 🌊', 'n'.repeat(60), 'Barra \\ e /', ' Espaço '][i]!,
    ...(i % 3 === 0 ? {} : { family: (['slowed', 'nightcore', 'atmospheric'] as const)[i % 3]! }),
    createdAt: `2026-07-0${i + 1}T10:20:30.400Z`,
    settings: { ...settings, presetId: 'custom' },
  }));
  const good = JSON.parse(serializePresetJson(presets, '2026-12-20T12:00:00.000Z'));
  const one = good.presets[0];
  const withPreset = (change: object) => ({ ...good, presets: [one, { ...one, id: 'custom-x', ...change }] });
  const files: [string, unknown][] = [
    ['como a extensão grava', good],
    ['sem datas', { ...good, exportedAt: '2026-12-20T12:00:00.000Z', presets: [{ ...one, createdAt: undefined }] }],
    ['data sem milésimos', withPreset({ createdAt: '2026-07-01T10:20:30Z' })],
    ['ajustes fora dos limites', withPreset({ settings: { speed: 9, reverbRoom: '???' } })],
    ['categoria nula', withPreset({ family: null })],
    ['categoria estranha', withPreset({ family: 'rock' })],
    ['data estranha', withPreset({ createdAt: 'ontem' })],
    ['sem id', withPreset({ id: ' ' })],
    ['sem nome', withPreset({ name: '  ' })],
    ['nome comprido', withPreset({ name: 'n'.repeat(61) })],
    ['sem ajustes', withPreset({ settings: undefined })],
    ['preset que não é objeto', { ...good, presets: [one, 7] }],
    ['sem presets', { ...good, presets: [] }],
    ['presets que não são lista', { ...good, presets: {} }],
    ['outra versão', { ...good, schemaVersion: 2 }],
    ['versão em texto', { ...good, schemaVersion: '1' }],
    ['outro app', { ...good, app: 'outro' }],
    ['lista solta', [one]],
    ['objeto vazio', {}],
  ];
  const texts: [string, string][] = [
    ...files.map(([name, file]): [string, string] => [name, JSON.stringify(file)]),
    ['vazio', ''],
    ['só espaços', ' \n '],
    ['cortado no meio', JSON.stringify(good).slice(0, 300)],
    ['não é JSON', 'ID3 música'],
  ];
  return texts.map(([name, text]) => {
    try {
      return { name, text, presets: parsePresetJson(text).presets };
    } catch {
      return { name, text, presets: null };
    }
  });
}
