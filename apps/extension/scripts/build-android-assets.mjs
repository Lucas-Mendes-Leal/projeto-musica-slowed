import { copyFileSync, mkdirSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { OFFICIAL_PRESETS, SCHEMA_VERSION } from '@slowcore/audio-presets';
import react from '@vitejs/plugin-react';
import { build } from 'vite';
import { renderIcon } from './generate-icons.mjs';

const scriptDir = dirname(fileURLToPath(import.meta.url));
const extensionDir = resolve(scriptDir, '..');
const androidResDir = resolve(extensionDir, '../android/app/src/main/res');
const androidAssetsDir = resolve(extensionDir, '../android/app/src/main/assets');
const localStudioAssetsDir = resolve(androidAssetsDir, 'local-studio');

const ANDROID_LAUNCHER_ICONS = [
  { density: 'mipmap-mdpi', size: 48 },
  { density: 'mipmap-hdpi', size: 72 },
  { density: 'mipmap-xhdpi', size: 96 },
  { density: 'mipmap-xxhdpi', size: 144 },
  { density: 'mipmap-xxxhdpi', size: 192 },
];

/**
 * Exporta os presets oficiais de packages/audio-presets para o app Android.
 * O Kotlin so traduz estes ajustes para efeitos nativos; nunca redefine valores.
 */
export function buildNativePresetCatalog() {
  return {
    schemaVersion: SCHEMA_VERSION,
    source: '@slowcore/audio-presets',
    presets: OFFICIAL_PRESETS.map((preset) => ({
      id: preset.id,
      label: preset.label,
      // Fase 8: nome curto para a mistura da Bolha ("Bass Boosted + Chuva")
      shortLabel: preset.shortLabel,
      family: preset.family,
      settings: preset.settings,
    })),
  };
}

async function buildAndroidAssets() {
  process.chdir(extensionDir);
  // Garante pasta de trabalho limpa antes de gerar os assets offline
  rmSync(androidAssetsDir, { recursive: true, force: true });
  mkdirSync(androidAssetsDir, { recursive: true });

  // 1. Build standalone da aba Arquivo Local com caminhos relativos ./assets/...
  await build({
    configFile: false,
    root: resolve(extensionDir, 'src/local-studio'),
    base: './',
    plugins: [react()],
    css: {
      postcss: extensionDir,
    },
    build: {
      outDir: localStudioAssetsDir,
      emptyOutDir: true,
      sourcemap: false,
      rollupOptions: {
        output: {
          manualChunks(id) {
            if (
              id.includes('node_modules/react-dom/') ||
              id.includes('node_modules/react/') ||
              id.includes('node_modules/scheduler/') ||
              id.includes('node_modules\\react-dom\\') ||
              id.includes('node_modules\\react\\') ||
              id.includes('node_modules\\scheduler\\')
            ) {
              return 'react-vendor';
            }
            return undefined;
          },
        },
      },
    },
  });

  // 2. Build em bundle unico IIFE para injecao em m.youtube.com e music.youtube.com
  await build({
    configFile: false,
    root: extensionDir,
    build: {
      outDir: androidAssetsDir,
      emptyOutDir: false,
      sourcemap: false,
      lib: {
        entry: resolve(extensionDir, 'src/android/injectEntry.ts'),
        name: 'SlowCoreAndroidInject',
        formats: ['iife'],
        fileName: () => 'slowcore-inject.js',
      },
      rollupOptions: {
        output: {
          entryFileNames: 'slowcore-inject.js',
          extend: false,
        },
      },
    },
  });

  // 2b. Gancho que entra no SoundCloud antes dos scripts do site (Etapa 10.9)
  await build({
    configFile: false,
    root: extensionDir,
    build: {
      outDir: androidAssetsDir,
      emptyOutDir: false,
      sourcemap: false,
      lib: {
        entry: resolve(extensionDir, 'src/android/siteMediaHookEntry.ts'),
        name: 'SlowCoreSiteMediaHook',
        formats: ['iife'],
        fileName: () => 'slowcore-media-hook.js',
      },
    },
  });

  // 3. Catalogo oficial de presets (fonte unica) para o motor AudioEffect nativo (Etapa 5B)
  writeFileSync(
    resolve(androidAssetsDir, 'audio-presets.json'),
    `${JSON.stringify(buildNativePresetCatalog(), null, 2)}\n`,
  );

  // 4. Loops de chuva CC0 (Etapa 6.5): a pagina pede pela ponte SlowCoreAndroid.readTextureBase64
  const texturesSourceDir = resolve(extensionDir, 'public/textures');
  const texturesTargetDir = resolve(androidAssetsDir, 'textures');
  mkdirSync(texturesTargetDir, { recursive: true });
  for (const name of readdirSync(texturesSourceDir)) {
    if (name.endsWith('.ogg') || name === 'CREDITOS.md') {
      copyFileSync(resolve(texturesSourceDir, name), resolve(texturesTargetDir, name));
    }
  }

  // 5. Icones Dark Studio para todas as densidades Android
  for (const { density, size } of ANDROID_LAUNCHER_ICONS) {
    const targetDir = resolve(androidResDir, density);
    mkdirSync(targetDir, { recursive: true });
    writeFileSync(resolve(targetDir, 'ic_launcher.png'), renderIcon(size));
  }

  console.log('Assets WebView e icones Android gerados em apps/android/app/src/main/.');
}

buildAndroidAssets().catch((error) => {
  console.error(error);
  process.exit(1);
});
