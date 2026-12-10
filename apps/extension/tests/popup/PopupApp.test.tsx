import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import {
  OFFICIAL_PRESETS,
  clampAudioSettings,
  combinePresets,
  getPresetById,
  type CustomPreset,
} from '@slowcore/audio-presets';
import { mergeSettingsPatch } from '../../src/background/storage';
import type {
  BackgroundMessage,
  BackgroundResponse,
  ExtensionStorageState,
  TabMediaStatus,
} from '../../src/shared/messages';
import { BANDCAMP_ORIGINS, SOUNDCLOUD_ORIGINS } from '../../src/shared/siteSupport';
import { App } from '../../src/popup/App';
import type { PopupBridge } from '../../src/popup/api';

function createMockBridge(options?: {
  supported?: boolean;
  rememberedForVideo?: boolean;
  customPresets?: CustomPreset[];
  tabStatusOverride?: Partial<TabMediaStatus>;
  grantedOrigins?: string[];
  nextActiveTabStatus?: TabMediaStatus;
  onRequestTabCapture?: () => Promise<{ readonly tabId: number; readonly streamId: string }>;
}) {
  const sentMessages: BackgroundMessage[] = [];
  const openLocalStudio = vi.fn();
  const requestTabCapture = vi.fn(
    options?.onRequestTabCapture ??
      (async () => ({ tabId: 77, streamId: 'mock-stream-77' })),
  );
  const requestSitePermission = vi.fn(async (origins: readonly string[]) => {
    for (const o of origins) {
      if (!grantedOrigins.includes(o)) {
        grantedOrigins.push(o);
      }
    }
    return true;
  });
  const removeSitePermission = vi.fn(async (origins: readonly string[]) => {
    for (const o of origins) {
      const idx = grantedOrigins.indexOf(o);
      if (idx >= 0) grantedOrigins.splice(idx, 1);
    }
    return true;
  });
  const grantedOrigins = [...(options?.grantedOrigins ?? [])];
  const supported = options?.supported ?? true;

  let state: ExtensionStorageState = {
    activeSettings: getPresetById('normal').settings,
    lastActivePresetId: 'slowed-reverb',
    perVideoSettings: {},
    customPresets: options?.customPresets ?? [],
  };

  let tabStatus: TabMediaStatus = {
    ...(supported
      ? {
          supported: true,
          platform: 'youtube-music',
          videoKey: 'youtube:track-123',
          trackTitle: 'Midnight Echo',
          hasVideoElement: true,
          adPlaying: false,
          audioContextState: 'running',
          rememberedForVideo: options?.rememberedForVideo ?? false,
          settings: getPresetById('normal').settings,
        }
      : {
          supported: false,
          platform: null,
          videoKey: null,
          trackTitle: null,
          hasVideoElement: false,
          adPlaying: false,
          audioContextState: 'uninitialized',
          rememberedForVideo: false,
          settings: getPresetById('normal').settings,
        }),
    ...options?.tabStatusOverride,
  };

  const bridge: PopupBridge = {
    async send(message: BackgroundMessage): Promise<BackgroundResponse> {
      sentMessages.push(message);

      switch (message.type) {
        case 'GET_STATE':
          return { state, tabStatus };

        case 'SET_GLOBAL_SETTINGS': {
          const next = mergeSettingsPatch(state.activeSettings, message.settings);
          const requestedCustomId =
            message.activeCustomPresetId === undefined
              ? state.activeCustomPresetId ?? null
              : message.activeCustomPresetId;
          state = {
            ...state,
            activeSettings: next,
            activeCustomPresetId:
              next.presetId === 'custom' ? requestedCustomId : null,
            lastActivePresetId:
              next.enabled && next.presetId !== 'normal'
                ? next.presetId
                : state.lastActivePresetId,
          };
          if (tabStatus.supported) {
            tabStatus = {
              ...tabStatus,
              settings: next,
              rememberedForVideo: false,
            };
          }
          return { state, tabStatus };
        }

        case 'TOGGLE_ACTIVE_TAB': {
          const current = tabStatus.supported
            ? tabStatus.settings
            : state.activeSettings;
          const isOn = current.enabled && current.presetId !== 'normal';
          const next = isOn
            ? { ...current, enabled: false }
            : current.presetId === 'normal'
              ? getPresetById(state.lastActivePresetId).settings
              : { ...current, enabled: true };
          state = { ...state, activeSettings: next };
          if (tabStatus.supported) {
            tabStatus = { ...tabStatus, settings: next };
          }
          return { state, tabStatus };
        }

        case 'REMEMBER_FOR_VIDEO': {
          const next = clampAudioSettings({
            ...state.activeSettings,
            ...message.settings,
          });
          if (tabStatus.supported) {
            tabStatus = {
              ...tabStatus,
              settings: next,
              rememberedForVideo: true,
            };
          }
          return { state, tabStatus };
        }

        case 'FORGET_FOR_VIDEO': {
          if (tabStatus.supported) {
            tabStatus = {
              ...tabStatus,
              settings: state.activeSettings,
              rememberedForVideo: false,
            };
          }
          return { state, tabStatus };
        }

        case 'SAVE_CUSTOM_PRESET': {
          const idx = state.customPresets.findIndex((p) => p.id === message.preset.id);
          const nextPresets = [...state.customPresets];
          if (idx >= 0) {
            nextPresets[idx] = message.preset;
          } else {
            nextPresets.push(message.preset);
          }
          state = {
            ...state,
            customPresets: nextPresets,
          };
          return { state };
        }

        case 'DELETE_CUSTOM_PRESET': {
          state = {
            ...state,
            customPresets: state.customPresets.filter((p) => p.id !== message.id),
          };
          return { state };
        }

        case 'ACTIVATE_OPTIONAL_SITE': {
          if (options?.nextActiveTabStatus) {
            tabStatus = options.nextActiveTabStatus;
          } else if (tabStatus.optionalSite) {
            tabStatus = {
              ...tabStatus,
              optionalSite: { ...tabStatus.optionalSite, granted: true },
            };
          }
          return { state, tabStatus };
        }

        case 'SYNC_OPTIONAL_SITES': {
          return { state, tabStatus };
        }

        case 'START_TAB_CAPTURE': {
          const nextSettings =
            !state.activeSettings.enabled || state.activeSettings.presetId === 'normal'
              ? getPresetById(state.lastActivePresetId).settings
              : state.activeSettings;
          state = { ...state, activeSettings: nextSettings };
          tabStatus = {
            supported: true,
            platform: 'tab-capture',
            videoKey: null,
            trackTitle: 'Spotify Web',
            hasVideoElement: true,
            adPlaying: false,
            audioContextState: 'running',
            rememberedForVideo: false,
            settings: nextSettings,
            drmRestricted: tabStatus.drmRestricted ?? null,
            tabCapture: {
              active: true,
              available: true,
              tabId: message.tabId ?? 77,
              speedControlActive: true,
              trackedMediaCount: 1,
              serviceLabel: 'Spotify Web',
            },
          };
          return { state, tabStatus };
        }

        case 'STOP_TAB_CAPTURE': {
          tabStatus = {
            supported: false,
            platform: null,
            videoKey: null,
            trackTitle: null,
            hasVideoElement: false,
            adPlaying: false,
            audioContextState: 'uninitialized',
            rememberedForVideo: false,
            settings: state.activeSettings,
            drmRestricted: {
              domain: 'spotify.com',
              serviceName: 'Spotify Web',
              reason:
                'O Spotify Web protege o áudio com DRM (Widevine/EME), bloqueando leitura pela Web Audio API no navegador.',
            },
            tabCapture: {
              active: false,
              available: true,
              tabId: null,
              speedControlActive: false,
              trackedMediaCount: 0,
              serviceLabel: 'Spotify Web',
            },
          };
          return { state, tabStatus };
        }

        case 'SET_TAB_LOOP': {
          tabStatus = { ...tabStatus, loop: message.loop };
          return { state, tabStatus };
        }

        case 'MARK_TAB_LOOP_POINT': {
          const current = tabStatus.loop ?? { repeatTrack: false, section: null, sectionActive: false };
          tabStatus = {
            ...tabStatus,
            loop:
              message.point === 'start'
                ? { ...current, section: { start: 10, end: current.section?.end ?? 200 } }
                : { ...current, section: { start: current.section?.start ?? 0, end: 30 }, sectionActive: true },
          };
          return { state, tabStatus };
        }

        default:
          return { state, tabStatus };
      }
    },
    openLocalStudio,
    requestSitePermission,
    removeSitePermission,
    requestTabCapture,
    getGrantedOptionalOrigins: async () => [...grantedOrigins],
  };

  return {
    bridge,
    sentMessages,
    openLocalStudio,
    requestSitePermission,
    removeSitePermission,
    requestTabCapture,
  };
}

function escapeRegExp(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

describe('Popup App', () => {
  it('renderiza todos os 19 presets oficiais, filtra categorias e aplica Sped Up, Ultra Slowed e Debaixo dAgua', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages } = createMockBridge();
    render(<App bridge={bridge} />);

    await screen.findByText(/Conectado: YouTube Music/i);

    for (const preset of OFFICIAL_PRESETS) {
      expect(
        screen.getByRole('button', {
          name: new RegExp(escapeRegExp(preset.shortLabel), 'i'),
        }),
      ).toBeInTheDocument();
    }

    // Testa filtros de categoria
    await user.click(screen.getByRole('button', { name: /^Acelerados$/i }));
    expect(screen.getByRole('button', { name: /Nightcore/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Sped Up/i })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Ultra Slowed/i })).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^Slowed$/i }));
    expect(screen.getByRole('button', { name: /Super Slowed/i })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^Ambiente$/i }));
    expect(screen.getByRole('button', { name: /Debaixo d'Água/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Rádio Antigo/i })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^Todos$/i }));

    await user.click(screen.getByRole('button', { name: /Sped Up/i }));
    await waitFor(() => {
      const btn = screen.getByRole('button', { name: /Sped Up/i });
      expect(btn).toHaveAttribute('aria-pressed', 'true');
    });

    await user.click(screen.getByRole('button', { name: /Ultra Slowed/i }));
    await waitFor(() => {
      expect(
        screen.getByRole('button', { name: /Ultra Slowed/i }),
      ).toHaveAttribute('aria-pressed', 'true');
    });

    // com Ultra Slowed ativo a fileira de mistura tambem mostra "Debaixo d'Água": o card da grade
    // tem o resumo "Fundo + Eco" no nome
    const underwaterCard = /Debaixo d'Água.*Fundo \+ Eco/i;
    await user.click(screen.getByRole('button', { name: underwaterCard }));
    await waitFor(() => {
      expect(screen.getByRole('button', { name: underwaterCard })).toHaveAttribute(
        'aria-pressed',
        'true',
      );
    });

    const setCalls = sentMessages.filter((m) => m.type === 'SET_GLOBAL_SETTINGS');
    expect(setCalls).toHaveLength(3);
    expect(setCalls[0]).toMatchObject({
      type: 'SET_GLOBAL_SETTINGS',
      settings: getPresetById('sped-up').settings,
    });
    expect(setCalls[1]).toMatchObject({
      type: 'SET_GLOBAL_SETTINGS',
      settings: getPresetById('ultra-slowed').settings,
    });
    expect(setCalls[2]).toMatchObject({
      type: 'SET_GLOBAL_SETTINGS',
      settings: getPresetById('underwater').settings,
    });
  });

  it('aciona botao mestre Ativo/Desligado enviando TOGGLE_ACTIVE_TAB', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages } = createMockBridge();
    render(<App bridge={bridge} />);

    const powerBtn = await screen.findByRole('button', { name: /^Desligado$/i });
    expect(powerBtn).toHaveAttribute('aria-pressed', 'false');

    await user.click(powerBtn);
    await waitFor(() => {
      expect(screen.getByRole('button', { name: /^Ativo$/i })).toHaveAttribute(
        'aria-pressed',
        'true',
      );
    });
    expect(sentMessages.some((m) => m.type === 'TOGGLE_ACTIVE_TAB')).toBe(true);
  });

  it('mostra aviso amigavel em aba fora do YouTube e permite escolher preset padrao', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages } = createMockBridge({ supported: false });
    render(<App bridge={bridge} />);

    await screen.findByText(/Aba fora do YouTube/i);
    expect(
      screen.getByText(/Você já pode deixar um preset escolhido abaixo/i),
    ).toBeInTheDocument();

    const rememberBtn = screen.getByRole('button', {
      name: /Lembrar nesta música/i,
    });
    expect(rememberBtn).toBeDisabled();

    await user.click(screen.getByRole('button', { name: /Daycore/i }));
    expect(
      sentMessages.some(
        (m) =>
          m.type === 'SET_GLOBAL_SETTINGS' && m.settings.presetId === 'daycore',
      ),
    ).toBe(true);
  });

  it('alterna Lembrar nesta musica entre REMEMBER_FOR_VIDEO e FORGET_FOR_VIDEO', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages } = createMockBridge();
    render(<App bridge={bridge} />);

    const rememberBtn = await screen.findByRole('button', {
      name: /Lembrar nesta música/i,
    });
    await user.click(rememberBtn);

    await waitFor(() => {
      expect(
        screen.getByRole('button', { name: /Lembrado nesta música/i }),
      ).toHaveAttribute('aria-pressed', 'true');
    });

    await user.click(
      screen.getByRole('button', { name: /Lembrado nesta música/i }),
    );
    await waitFor(() => {
      expect(
        screen.getByRole('button', { name: /Lembrar nesta música/i }),
      ).toHaveAttribute('aria-pressed', 'false');
    });

    expect(sentMessages.some((m) => m.type === 'REMEMBER_FOR_VIDEO')).toBe(true);
    expect(sentMessages.some((m) => m.type === 'FORGET_FOR_VIDEO')).toBe(true);
  });

  it('permite salvar e excluir presets personalizados', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages } = createMockBridge();
    render(<App bridge={bridge} />);

    await screen.findByText(/Conectado: YouTube Music/i);

    await user.click(screen.getByRole('button', { name: /\+ Salvar preset/i }));
    const nameInput = screen.getByLabelText(/Nome do novo preset/i);
    await user.type(nameInput, 'Super Slowed 0.68x');
    await user.click(screen.getByRole('button', { name: /^Salvar$/i }));

    await screen.findByText('Super Slowed 0.68x');
    expect(
      sentMessages.some(
        (m) =>
          m.type === 'SAVE_CUSTOM_PRESET' &&
          m.preset.name === 'Super Slowed 0.68x',
      ),
    ).toBe(true);

    await user.click(
      screen.getByRole('button', { name: /Excluir preset Super Slowed 0\.68x/i }),
    );
    await waitFor(() => {
      expect(screen.queryByText('Super Slowed 0.68x')).not.toBeInTheDocument();
    });
    expect(sentMessages.some((m) => m.type === 'DELETE_CUSTOM_PRESET')).toBe(true);
  });

  it('abre Ajuste fino (Manual), atualiza velocidade/ambiente/graves e envia preset custom', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages } = createMockBridge();
    render(<App bridge={bridge} />);

    const toggleAccordion = await screen.findByRole('button', {
      name: /Ajuste fino \(Manual\)/i,
    });
    await user.click(toggleAccordion);

    const speedInput = screen.getByLabelText('Velocidade');
    fireEvent.change(speedInput, { target: { value: '0.68' } });
    expect(screen.getByText('0.68x')).toBeInTheDocument();

    const roomSelect = screen.getByLabelText(/Ambiente do eco/i);
    await user.selectOptions(roomSelect, 'cathedral');

    const bassInput = screen.getByLabelText(/Graves \(Bass Boost\)/i);
    fireEvent.change(bassInput, { target: { value: '5.5' } });
    expect(screen.getByText('+5.5 dB')).toBeInTheDocument();

    const lowPassInput = screen.getByLabelText(/Filtro anti-chiado \/ Abafamento/i);
    fireEvent.change(lowPassInput, { target: { value: '550' } });
    expect(screen.getByText('550 Hz')).toBeInTheDocument();

    const highPassInput = screen.getByLabelText(/Corte de graves/i);
    fireEvent.change(highPassInput, { target: { value: '350' } });
    expect(screen.getByText('350 Hz')).toBeInTheDocument();

    const saturationInput = screen.getByLabelText(/Calor \/ Vinil/i);
    fireEvent.change(saturationInput, { target: { value: '45' } });
    expect(screen.getByText('45%')).toBeInTheDocument();

    const customSetCalls = sentMessages.filter(
      (m) => m.type === 'SET_GLOBAL_SETTINGS' && m.settings.presetId === 'custom',
    );
    expect(customSetCalls.length).toBeGreaterThanOrEqual(6);
  });

  it('chama openLocalStudio ao clicar em Arquivo local', async () => {
    const user = userEvent.setup();
    const { bridge, openLocalStudio } = createMockBridge();
    render(<App bridge={bridge} />);

    await user.click(await screen.findByRole('button', { name: /Arquivo local/i }));
    expect(openLocalStudio).toHaveBeenCalledTimes(1);
  });

  it('exibe explicacao transparente de DRM no Spotify Web', async () => {
    const { bridge } = createMockBridge({
      supported: false,
      tabStatusOverride: {
        drmRestricted: {
          domain: 'spotify.com',
          serviceName: 'Spotify Web',
          reason:
            'O Spotify Web protege o áudio com DRM (Widevine/EME), bloqueando leitura pela Web Audio API.',
        },
      },
    });
    render(<App bridge={bridge} />);

    await screen.findByText(/Spotify Web protegido por DRM/i);
    expect(screen.getByText(/Widevine\/EME/i)).toBeInTheDocument();
  });

  it('permite autorizar SoundCloud em 1 clique e gerenciar Bandcamp na secao Sites extras', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages, requestSitePermission } = createMockBridge({
      supported: false,
      tabStatusOverride: {
        optionalSite: {
          label: 'SoundCloud',
          origins: SOUNDCLOUD_ORIGINS,
          platformHint: 'soundcloud',
          granted: false,
        },
      },
      nextActiveTabStatus: {
        supported: true,
        platform: 'soundcloud',
        videoKey: 'soundcloud:artista/faixa',
        trackTitle: 'Faixa SC',
        hasVideoElement: true,
        adPlaying: false,
        audioContextState: 'running',
        rememberedForVideo: false,
        settings: getPresetById('normal').settings,
        optionalSite: {
          label: 'SoundCloud',
          origins: SOUNDCLOUD_ORIGINS,
          platformHint: 'soundcloud',
          granted: true,
        },
      },
    });
    render(<App bridge={bridge} />);

    const enableScBtn = await screen.findByRole('button', {
      name: /Ativar SlowCore em SoundCloud/i,
    });
    await user.click(enableScBtn);

    expect(requestSitePermission).toHaveBeenCalledWith(SOUNDCLOUD_ORIGINS);
    await screen.findByText(/Conectado: SoundCloud/i);
    expect(sentMessages.some((m) => m.type === 'ACTIVATE_OPTIONAL_SITE')).toBe(true);

    // Abre acordeao Sites extras e ativa Bandcamp
    await user.click(
      screen.getByRole('button', { name: /Sites extras \(SoundCloud, Bandcamp e HTML5\)/i }),
    );
    await user.click(screen.getByRole('button', { name: /Ativar Bandcamp/i }));
    expect(requestSitePermission).toHaveBeenCalledWith(BANDCAMP_ORIGINS);
  });

  it('oferece card Personalizado, categoriza salvos, mostra Ativo e permite Alterar preset salvo', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages } = createMockBridge({
      customPresets: [
        {
          id: 'saved-slowed-1',
          name: 'Slowed Madrugada',
          family: 'slowed',
          createdAt: '2026-12-08T10:00:00.000Z',
          settings: {
            ...getPresetById('slowed-reverb').settings,
            presetId: 'custom',
            speed: 0.82,
          },
        },
        {
          id: 'saved-night-1',
          name: 'Nightcore Turbo',
          family: 'nightcore',
          createdAt: '2026-12-08T10:05:00.000Z',
          settings: {
            ...getPresetById('nightcore').settings,
            presetId: 'custom',
            speed: 1.24,
          },
        },
      ],
    });
    render(<App bridge={bridge} />);

    await screen.findByText(/Conectado: YouTube Music/i);

    // 1. Clicar no card Personalizado abre o painel manual e ativa presetId custom
    const customCard = screen.getByRole('button', { name: /Personalizado/i });
    await user.click(customCard);
    expect(customCard).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByLabelText('Velocidade')).toBeInTheDocument();

    // 2. Filtrar salvos por Acelerados mostra apenas Nightcore Turbo
    await user.click(
      screen.getByRole('button', { name: /Filtrar salvos: Acelerados/i }),
    );
    expect(screen.queryByText('Slowed Madrugada')).not.toBeInTheDocument();
    expect(screen.getByText('Nightcore Turbo')).toBeInTheDocument();

    // Volta para Todas e aplica Slowed Madrugada -> deve ficar marcado como Ativo
    await user.click(screen.getByRole('button', { name: /Filtrar salvos: Todas/i }));
    const savedBtn = screen.getByRole('button', { name: /^Slowed Madrugada/i });
    await user.click(savedBtn);
    await waitFor(() => {
      expect(savedBtn).toHaveAttribute('aria-pressed', 'true');
    });
    expect(customCard).toHaveAttribute('aria-pressed', 'false');

    // 3. Clica em Alterar preset Slowed Madrugada -> muda categoria, nome e velocidade e salva no mesmo id
    await user.click(
      screen.getByRole('button', { name: /Alterar preset Slowed Madrugada/i }),
    );
    const nameInput = screen.getByLabelText(/Editando preset/i);
    await user.clear(nameInput);
    await user.type(nameInput, 'Ambiente Fita');
    await user.selectOptions(
      screen.getByLabelText(/Categoria do preset personalizado/i),
      'atmospheric',
    );
    fireEvent.change(screen.getByLabelText('Velocidade'), { target: { value: '0.96' } });
    await user.click(screen.getByRole('button', { name: /Salvar alterações/i }));

    await screen.findByText('Ambiente Fita');
    expect(
      sentMessages.some(
        (m) =>
          m.type === 'SAVE_CUSTOM_PRESET' &&
          m.preset.id === 'saved-slowed-1' &&
          m.preset.name === 'Ambiente Fita' &&
          m.preset.family === 'atmospheric' &&
          m.preset.settings.speed === 0.96,
      ),
    ).toBe(true);
  });

  it('ativa e encerra Modo Compatibilidade (Beta) no Spotify Web e troca presets durante a captura', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages, requestTabCapture } = createMockBridge({
      supported: false,
      tabStatusOverride: {
        drmRestricted: {
          domain: 'spotify.com',
          serviceName: 'Spotify Web',
          reason:
            'O Spotify Web protege o áudio com DRM (Widevine/EME), bloqueando leitura pela Web Audio API no navegador.',
        },
        tabCapture: {
          active: false,
          available: true,
          tabId: null,
          speedControlActive: false,
          trackedMediaCount: 0,
          serviceLabel: 'Spotify Web',
        },
      },
    });
    render(<App bridge={bridge} />);

    const startBtn = await screen.findByRole('button', {
      name: /Ativar Modo Compatibilidade \(Beta\)/i,
    });
    await user.click(startBtn);

    expect(requestTabCapture).toHaveBeenCalledTimes(1);
    await screen.findByText(/Modo Compatibilidade ativo \(Beta\)/i);
    expect(screen.getByText(/Modo Compatibilidade · Spotify Web/i)).toBeInTheDocument();
    expect(sentMessages.some((m) => m.type === 'START_TAB_CAPTURE')).toBe(true);

    await user.click(screen.getByRole('button', { name: /Nightcore/i }));
    await waitFor(() => {
      expect(screen.getByRole('button', { name: /Nightcore/i })).toHaveAttribute(
        'aria-pressed',
        'true',
      );
    });

    await user.click(screen.getByRole('button', { name: /Encerrar captura/i }));
    await screen.findByText(/Spotify Web protegido por DRM/i);
    expect(sentMessages.some((m) => m.type === 'STOP_TAB_CAPTURE')).toBe(true);
  });
});

describe('Popup App · misturar velocidade com ambiente (Fase 6.2)', () => {
  const mixRow = () => screen.queryByRole('group', { name: 'Misturar com ambiente' });

  it('mostra a fileira so com preset de velocidade ligado e aplica a mistura', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages } = createMockBridge();
    render(<App bridge={bridge} />);
    await screen.findByText(/Conectado: YouTube Music/i);

    expect(mixRow()).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Nightcore.*1\.28x/i }));
    const row = await screen.findByRole('group', { name: 'Misturar com ambiente' });
    expect(within(row).getByRole('button', { name: 'Nenhum' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );

    await user.click(within(row).getByRole('button', { name: "Debaixo d'Água" }));
    await waitFor(() => {
      expect(screen.getByTestId('mixed-preset-badge')).toHaveTextContent(
        "Nightcore + Debaixo d'Água",
      );
    });
    expect(
      within(mixRow()!).getByRole('button', { name: "Debaixo d'Água" }),
    ).toHaveAttribute('aria-pressed', 'true');

    const setCalls = sentMessages.filter((m) => m.type === 'SET_GLOBAL_SETTINGS');
    expect(setCalls.at(-1)).toMatchObject({
      settings: combinePresets('nightcore', 'underwater'),
      activeCustomPresetId: null,
    });
  });

  it('trocar de velocidade mantem o ambiente e Nenhum volta ao preset puro', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages } = createMockBridge();
    render(<App bridge={bridge} />);
    await screen.findByText(/Conectado: YouTube Music/i);

    await user.click(screen.getByRole('button', { name: /Nightcore.*1\.28x/i }));
    await user.click(
      within(await screen.findByRole('group', { name: 'Misturar com ambiente' })).getByRole(
        'button',
        { name: 'Phonk' },
      ),
    );
    await user.click(screen.getByRole('button', { name: /^Slowed \+ Reverb/i }));
    await waitFor(() => {
      expect(screen.getByTestId('mixed-preset-badge')).toHaveTextContent(
        'Slowed + Reverb + Phonk',
      );
    });

    await user.click(within(mixRow()!).getByRole('button', { name: 'Nenhum' }));
    await waitFor(() => {
      expect(screen.queryByTestId('mixed-preset-badge')).not.toBeInTheDocument();
    });

    const settings = sentMessages
      .filter((m) => m.type === 'SET_GLOBAL_SETTINGS')
      .map((m) => (m.type === 'SET_GLOBAL_SETTINGS' ? m.settings : null));
    expect(settings.at(-2)).toEqual(combinePresets('slowed-reverb', 'phonk-drive'));
    expect(settings.at(-1)).toEqual(getPresetById('slowed-reverb').settings);
  });

  it('escolher um ambiente na grade continua aplicando ele sozinho', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages } = createMockBridge();
    render(<App bridge={bridge} />);
    await screen.findByText(/Conectado: YouTube Music/i);

    await user.click(screen.getByRole('button', { name: /Nightcore.*1\.28x/i }));
    await user.click(
      within(await screen.findByRole('group', { name: 'Misturar com ambiente' })).getByRole(
        'button',
        { name: 'Lo-Fi Vinil' },
      ),
    );
    await user.click(screen.getByRole('button', { name: /Shopping Vazio.*Catedral/i }));

    await waitFor(() => expect(mixRow()).not.toBeInTheDocument());
    const last = sentMessages.filter((m) => m.type === 'SET_GLOBAL_SETTINGS').at(-1);
    expect(last).toMatchObject({ settings: getPresetById('empty-mall').settings });
  });
});


describe('Popup App · misturar ate 2 ambientes (Fase 7.3)', () => {
  const mixRow = () => screen.getByRole('group', { name: 'Misturar com ambiente' });

  it('Slowed + Bass Boosted + Chuva, com chips que nao combinam apagados', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages } = createMockBridge();
    render(<App bridge={bridge} />);
    await screen.findByText(/Conectado: YouTube Music/i);

    await user.click(screen.getByRole('button', { name: /^Slowed \+ Reverb/i }));
    await screen.findByRole('group', { name: 'Misturar com ambiente' });
    await user.click(within(mixRow()).getByRole('button', { name: 'Bass Boosted' }));
    // com Bass Boosted escolhido, o Rádio Antigo fica apagado com o motivo
    await waitFor(() => {
      expect(within(mixRow()).getByRole('button', { name: 'Rádio Antigo' })).toHaveAttribute(
        'aria-disabled',
        'true',
      );
    });
    expect(
      within(mixRow()).getByRole('button', { name: 'Rádio Antigo' }).getAttribute('title'),
    ).toContain('Rádio Antigo');
    await user.click(within(mixRow()).getByRole('button', { name: 'Chuva' }));

    await waitFor(() => {
      expect(screen.getByTestId('mixed-preset-badge')).toHaveTextContent(
        'Slowed + Reverb + Bass Boosted + Chuva',
      );
    });
    for (const name of ['Chuva', 'Bass Boosted']) {
      expect(within(mixRow()).getByRole('button', { name })).toHaveAttribute('aria-pressed', 'true');
    }
    const cassette = within(mixRow()).getByRole('button', { name: 'Fita Cassete' });
    expect(cassette).toHaveAttribute('aria-disabled', 'true');
    expect(cassette.getAttribute('title')).toContain('Máximo de 2');

    const before = sentMessages.length;
    await user.click(cassette);
    expect(sentMessages.length).toBe(before);

    const setCalls = sentMessages.filter((m) => m.type === 'SET_GLOBAL_SETTINGS');
    expect(setCalls.at(-1)).toMatchObject({
      settings: combinePresets('slowed-reverb', 'bass-boost', 'rain'),
    });

    // tocar de novo desmarca so aquele
    await user.click(within(mixRow()).getByRole('button', { name: 'Bass Boosted' }));
    await waitFor(() => {
      expect(screen.getByTestId('mixed-preset-badge')).toHaveTextContent('Slowed + Reverb + Chuva');
    });
  });
});

describe('personalizado de velocidade + ambiente (Etapa 7.7)', () => {
  const meuSlowed: CustomPreset = {
    id: 'saved-slowed-mix',
    name: 'Meu Slowed',
    family: 'slowed',
    createdAt: '2026-12-09T10:00:00.000Z',
    settings: { ...getPresetById('slowed-reverb').settings, presetId: 'custom', speed: 0.8 },
  };
  const meuAmbiente: CustomPreset = {
    id: 'saved-amb',
    name: 'Meu Ambiente',
    family: 'atmospheric',
    createdAt: '2026-12-09T10:05:00.000Z',
    settings: { ...getPresetById('lofi').settings, presetId: 'custom', speed: 1 },
  };

  it('mistura num personalizado Slowed, guarda de qual veio e Nenhum volta a ele', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages } = createMockBridge({ customPresets: [meuSlowed, meuAmbiente] });
    render(<App bridge={bridge} />);
    await screen.findByText(/Conectado: YouTube Music/i);

    await user.click(screen.getByRole('button', { name: /^Meu Slowed/i }));
    const row = await screen.findByRole('group', { name: 'Misturar com ambiente' });
    await user.click(within(row).getByRole('button', { name: 'Chuva' }));
    await user.click(within(row).getByRole('button', { name: 'Bass Boosted' }));

    const globals = () =>
      sentMessages.filter(
        (m): m is Extract<BackgroundMessage, { type: 'SET_GLOBAL_SETTINGS' }> =>
          m.type === 'SET_GLOBAL_SETTINGS',
      );
    await waitFor(() => {
      const last = globals().at(-1)!;
      expect(last.settings.presetId).toBe('custom');
      expect(last.settings.speed).toBe(0.8);
      expect(last.settings.ambienceId).toBe('bass-boost');
      expect(last.settings.secondAmbienceId).toBe('rain');
      expect(last.activeCustomPresetId).toBe('saved-slowed-mix');
    });
    expect(await screen.findByText('Meu Slowed + Bass Boosted + Chuva')).toBeInTheDocument();

    await user.click(within(row).getByRole('button', { name: 'Nenhum' }));
    await waitFor(() => {
      const last = globals().at(-1)!;
      expect(last.settings.ambienceId ?? null).toBeNull();
      expect(last.settings.rainLevel ?? 0).toBe(0);
      expect(last.settings.speed).toBe(0.8);
      expect(last.activeCustomPresetId).toBe('saved-slowed-mix');
    });

    // personalizado da família Ambiente não mistura
    await user.click(screen.getByRole('button', { name: /^Meu Ambiente/i }));
    await waitFor(() => {
      expect(screen.queryByRole('group', { name: 'Misturar com ambiente' })).toBeNull();
    });
  });
});

describe('Popup App · Repetir (Fase 10)', () => {
  it('Repetir: liga "Repetir música", marca o trecho, digita o fim e limpa', async () => {
    const user = userEvent.setup();
    const { bridge, sentMessages } = createMockBridge({
      tabStatusOverride: { duration: 200, currentTime: 12 },
    });
    render(<App bridge={bridge} />);

    const repeatTrack = await screen.findByRole('button', { name: /Repetir música\s*Desligado/i });
    // fechado: só a linha com os dois botões
    expect(screen.queryByRole('button', { name: /Marcar início/i })).toBeNull();
    const sectionToggle = screen.getByRole('button', { name: /Trecho\s*Escolher/i });
    expect(sectionToggle).toHaveAttribute('aria-expanded', 'false');
    await user.click(sectionToggle);
    expect(sectionToggle).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByRole('button', { name: /Repetir trecho: Desligado/i })).toBeDisabled();

    await user.click(repeatTrack);
    await waitFor(() => {
      expect(screen.getByRole('button', { name: /Repetir música\s*Ligado/i })).toHaveAttribute(
        'aria-pressed',
        'true',
      );
    });
    expect(sentMessages).toContainEqual({
      type: 'SET_TAB_LOOP',
      loop: { repeatTrack: true, section: null, sectionActive: false },
    });

    await user.click(screen.getByRole('button', { name: /Marcar início/i }));
    await user.click(screen.getByRole('button', { name: /Marcar fim/i }));
    expect(sentMessages).toContainEqual({ type: 'MARK_TAB_LOOP_POINT', point: 'start' });
    expect(sentMessages).toContainEqual({ type: 'MARK_TAB_LOOP_POINT', point: 'end' });

    await waitFor(() => {
      expect(screen.getByLabelText('Início')).toHaveValue('0:10');
      expect(screen.getByLabelText('Fim')).toHaveValue('0:30');
    });
    expect(screen.getByRole('button', { name: /Repetir trecho: Ligado/i })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    // fechado de novo, o botão mostra o trecho ligado
    await user.click(screen.getByRole('button', { name: /Trecho\s*0:10–0:30 · ligado/i }));
    expect(screen.queryByRole('button', { name: /Marcar início/i })).toBeNull();
    await user.click(screen.getByRole('button', { name: /Trecho\s*0:10–0:30/i }));

    const endInput = screen.getByLabelText('Fim');
    await user.clear(endInput);
    await user.type(endInput, '0:45{Enter}');
    await waitFor(() => {
      expect(sentMessages).toContainEqual({
        type: 'SET_TAB_LOOP',
        loop: { repeatTrack: true, section: { start: 10, end: 45 }, sectionActive: true },
      });
    });

    // texto inválido volta ao valor de antes, sem mandar nada
    const before = sentMessages.length;
    await user.clear(endInput);
    await user.type(endInput, 'abc{Enter}');
    expect(endInput).toHaveValue('0:45');
    expect(sentMessages.length).toBe(before);

    await user.click(screen.getByRole('button', { name: /Limpar/i }));
    await waitFor(() => {
      expect(screen.getByLabelText('Início')).toHaveValue('');
    });
    expect(sentMessages.at(-1)).toEqual({
      type: 'SET_TAB_LOOP',
      loop: { repeatTrack: true, section: null, sectionActive: false },
    });
  });

  it('Repetir: "Lembrar nesta música" leva a repetição junto', async () => {
    const user = userEvent.setup();
    const loop = { repeatTrack: true, section: null, sectionActive: false };
    const { bridge, sentMessages } = createMockBridge({ tabStatusOverride: { loop } });
    render(<App bridge={bridge} />);

    await user.click(await screen.findByRole('button', { name: /Lembrar nesta música/i }));
    expect(sentMessages.find((m) => m.type === 'REMEMBER_FOR_VIDEO')).toMatchObject({ loop });
  });

  it('Repetir: some fora de vídeo e fica desativado sem player', async () => {
    const unsupported = createMockBridge({ supported: false });
    const { unmount } = render(<App bridge={unsupported.bridge} />);
    await screen.findByText(/para\s+ouvir ao vivo/i);
    expect(screen.queryByRole('button', { name: /Repetir música/i })).toBeNull();
    unmount();

    const noVideo = createMockBridge({ tabStatusOverride: { hasVideoElement: false } });
    render(<App bridge={noVideo.bridge} />);
    expect(await screen.findByRole('button', { name: /Repetir música/i })).toBeDisabled();
    expect(screen.getByText(/Dê play na música para poder repetir/i)).toBeInTheDocument();
  });
});
