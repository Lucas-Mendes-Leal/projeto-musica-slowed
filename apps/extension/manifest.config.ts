import { defineManifest } from '@crxjs/vite-plugin';

export default defineManifest({
  manifest_version: 3,
  name: 'SlowCore Studio',
  version: '0.14.0',
  description:
    'Transforme músicas no YouTube, YouTube Music, SoundCloud, Bandcamp, players HTML5 e arquivos locais em Slowed + Reverb, Nightcore, Sped Up e Lo-Fi, 100% local.',
  icons: {
    16: 'icons/icon-16.png',
    32: 'icons/icon-32.png',
    48: 'icons/icon-48.png',
    128: 'icons/icon-128.png',
  },
  permissions: ['storage', 'activeTab', 'scripting', 'tabCapture', 'offscreen'],
  host_permissions: [
    'https://www.youtube.com/*',
    'https://m.youtube.com/*',
    'https://music.youtube.com/*',
  ],
  optional_host_permissions: [
    'https://soundcloud.com/*',
    'https://*.soundcloud.com/*',
    'https://bandcamp.com/*',
    'https://*.bandcamp.com/*',
    'https://*/*',
    'http://*/*',
  ],
  web_accessible_resources: [
    {
      resources: ['assets/*', 'textures/*'],
      matches: ['https://*/*', 'http://*/*'],
    },
  ],
  background: {
    service_worker: 'src/background/index.ts',
    type: 'module',
  },
  content_scripts: [
    {
      matches: [
        'https://www.youtube.com/*',
        'https://m.youtube.com/*',
        'https://music.youtube.com/*',
      ],
      js: ['src/content/index.ts'],
      run_at: 'document_idle',
    },
  ],
  action: {
    default_title: 'SlowCore Studio',
    default_popup: 'src/popup/index.html',
    default_icon: {
      16: 'icons/icon-16.png',
      32: 'icons/icon-32.png',
      48: 'icons/icon-48.png',
    },
  },
  commands: {
    'toggle-effect': {
      suggested_key: {
        default: 'Alt+Shift+S',
      },
      description: 'Ligar ou desligar o efeito SlowCore Studio na aba atual',
    },
    'cycle-quick-preset': {
      suggested_key: {
        default: 'Alt+Shift+N',
      },
      description: 'Alternar rapidamente entre Slowed + Reverb e Nightcore',
    },
  },
});
