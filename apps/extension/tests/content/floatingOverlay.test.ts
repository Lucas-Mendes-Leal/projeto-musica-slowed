// @vitest-environment jsdom
import { fireEvent } from '@testing-library/react';
import {
  OFFICIAL_PRESETS,
  combinePresets,
  getPresetById,
  type CustomPreset,
} from '@slowcore/audio-presets';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { FLOATING_OVERLAY_CSS } from '../../src/content/floatingOverlayStyles.js';
import {
  FLOATING_OVERLAY_HOST_ID,
  FloatingOverlayController,
  clampTriggerTopPercent,
  shouldShowFloatingOverlay,
  type FloatingOverlayCallbacks,
} from '../../src/content/floatingOverlay.js';
import type { TabMediaStatus } from '../../src/shared/messages.js';
import { toggleAmbienceForCurrent } from '../../src/shared/presetSelection.js';

if (typeof window !== 'undefined' && typeof window.PointerEvent === 'undefined') {
  window.PointerEvent = window.MouseEvent as unknown as typeof PointerEvent;
}

function createCallbacks(): FloatingOverlayCallbacks {
  return {
    onSelectPreset: vi.fn(),
    onTogglePower: vi.fn(),
    onManualChange: vi.fn(),
    onReset: vi.fn(),
    onToggleRemember: vi.fn(),
    onOpenLocalStudio: vi.fn(),
  };
}

function createStatus(overrides?: Partial<TabMediaStatus>): TabMediaStatus {
  return {
    supported: true,
    platform: 'youtube-mobile',
    videoKey: 'youtube:mob123',
    trackTitle: 'Faixa Teste Mobile',
    hasVideoElement: true,
    adPlaying: false,
    audioContextState: 'running',
    rememberedForVideo: false,
    settings: getPresetById('normal').settings,
    ...overrides,
  };
}

describe('floatingOverlay helpers', () => {
  it('decide visibilidade para m.youtube.com, viewport estreita, touch e desktop', () => {
    expect(
      shouldShowFloatingOverlay({
        platform: null,
        viewportWidth: 390,
        isCoarsePointer: true,
      }),
    ).toBe(false);

    expect(
      shouldShowFloatingOverlay({
        platform: 'youtube-mobile',
        viewportWidth: 1200,
        isCoarsePointer: false,
      }),
    ).toBe(true);

    expect(
      shouldShowFloatingOverlay({
        platform: 'youtube',
        viewportWidth: 1366,
        isCoarsePointer: false,
      }),
    ).toBe(false);

    expect(
      shouldShowFloatingOverlay({
        platform: 'youtube',
        viewportWidth: 820,
        isCoarsePointer: false,
      }),
    ).toBe(true);

    expect(
      shouldShowFloatingOverlay({
        platform: 'youtube-music',
        viewportWidth: 1366,
        isCoarsePointer: true,
      }),
    ).toBe(true);

    expect(
      shouldShowFloatingOverlay({
        platform: 'youtube',
        viewportWidth: 1366,
        isCoarsePointer: false,
        forceVisible: true,
      }),
    ).toBe(true);
  });

  it('limita posicao vertical do botao flutuante entre 12% e 84%', () => {
    expect(clampTriggerTopPercent(-20)).toBe(12);
    expect(clampTriggerTopPercent(48.4)).toBe(48);
    expect(clampTriggerTopPercent(99)).toBe(84);
    expect(clampTriggerTopPercent(Number.NaN)).toBe(62);
  });
});

describe('FloatingOverlayController (Shadow DOM)', () => {
  let controller: FloatingOverlayController | null = null;

  afterEach(() => {
    controller?.dispose();
    controller = null;
    document.body.innerHTML = '';
  });

  it('monta em Shadow DOM isolado de forma idempotente, abre/fecha e limpa no dispose', () => {
    const callbacks = createCallbacks();
    controller = new FloatingOverlayController({ callbacks });

    controller.mount();
    controller.mount();

    const hosts = document.querySelectorAll(`#${FLOATING_OVERLAY_HOST_ID}`);
    expect(hosts).toHaveLength(1);

    const shadow = controller.getShadowRoot();
    expect(shadow).not.toBeNull();
    expect(shadow?.querySelector('style')?.textContent).toContain('.sc-drawer');

    controller.setVisible(true);
    const trigger = shadow?.querySelector('.sc-trigger') as HTMLButtonElement;
    const dialog = shadow?.querySelector('[role="dialog"]') as HTMLElement;
    const backdrop = shadow?.querySelector('.sc-backdrop') as HTMLDivElement;

    expect(dialog.hidden).toBe(true);
    fireEvent.click(trigger);
    expect(controller.isOpen()).toBe(true);
    expect(dialog.hidden).toBe(false);

    fireEvent.keyDown(document, { key: 'Escape' });
    expect(controller.isOpen()).toBe(false);
    expect(dialog.hidden).toBe(true);

    fireEvent.click(trigger);
    expect(controller.isOpen()).toBe(true);
    fireEvent.click(backdrop);
    expect(controller.isOpen()).toBe(false);

    controller.dispose();
    expect(document.getElementById(FLOATING_OVERLAY_HOST_ID)).toBeNull();
  });

  it('renderiza os 19 presets, filtra categorias e dispara acoes rapidas e manuais', () => {
    const callbacks = createCallbacks();
    controller = new FloatingOverlayController({ callbacks });
    controller.mount();
    controller.update(
      createStatus({
        settings: getPresetById('slowed-reverb').settings,
        rememberedForVideo: true,
        adPlaying: true,
      }),
      { visible: true },
    );
    controller.open();

    const shadow = controller.getShadowRoot()!;
    const trigger = shadow.querySelector('.sc-trigger') as HTMLButtonElement;
    expect(trigger.textContent).toContain('0.85x');

    // Alerta de anuncio visivel e titulo seguro via textContent
    const adBanner = shadow.querySelector('.sc-ad-banner') as HTMLDivElement;
    expect(adBanner.hidden).toBe(false);
    expect(shadow.querySelector('.sc-subtitle')?.textContent).toBe(
      'YouTube Mobile · Faixa Teste Mobile',
    );

    // Todos os 19 presets presentes e Slowed + Reverb marcado como Ativo
    const presetButtons = shadow.querySelectorAll('[data-preset-id]');
    expect(presetButtons).toHaveLength(OFFICIAL_PRESETS.length);
    const slowedBtn = shadow.querySelector(
      '[data-preset-id="slowed-reverb"]',
    ) as HTMLButtonElement;
    expect(slowedBtn.getAttribute('aria-pressed')).toBe('true');

    // Filtra categoria Ambiente -> mostra Lo-Fi Vinil, esconde Nightcore
    const tabs = Array.from(shadow.querySelectorAll('.sc-tab')) as HTMLButtonElement[];
    const ambientTab = tabs.find((btn) => btn.textContent === 'Ambiente')!;
    fireEvent.click(ambientTab);

    const nightcoreBtn = shadow.querySelector(
      '[data-preset-id="nightcore"]',
    ) as HTMLButtonElement;
    const lofiBtn = shadow.querySelector(
      '[data-preset-id="lofi"]',
    ) as HTMLButtonElement;
    expect(nightcoreBtn.hidden).toBe(true);
    expect(lofiBtn.hidden).toBe(false);

    // Aplica preset, power, lembrar e arquivo local
    fireEvent.click(lofiBtn);
    expect(callbacks.onSelectPreset).toHaveBeenCalledWith('lofi');

    const powerBtn = Array.from(shadow.querySelectorAll('.sc-btn')).find(
      (btn) => btn.textContent === 'Ativo',
    ) as HTMLButtonElement;
    fireEvent.click(powerBtn);
    expect(callbacks.onTogglePower).toHaveBeenCalledTimes(1);

    const rememberBtn = Array.from(shadow.querySelectorAll('.sc-btn')).find(
      (btn) => btn.textContent === 'Lembrado',
    ) as HTMLButtonElement;
    fireEvent.click(rememberBtn);
    expect(callbacks.onToggleRemember).toHaveBeenCalledTimes(1);

    const localBtn = Array.from(shadow.querySelectorAll('.sc-btn')).find(
      (btn) => btn.textContent === 'Arquivo local',
    ) as HTMLButtonElement;
    fireEvent.click(localBtn);
    expect(callbacks.onOpenLocalStudio).toHaveBeenCalledTimes(1);

    // Painel manual expande e dispara mudancas + restaurar
    const manualToggle = shadow.querySelector('.sc-manual-toggle') as HTMLButtonElement;
    const manualPanel = shadow.querySelector('#sc-mobile-manual-panel') as HTMLDivElement;
    expect(manualPanel.hidden).toBe(true);
    fireEvent.click(manualToggle);
    expect(manualPanel.hidden).toBe(false);
    expect(manualToggle.getAttribute('aria-expanded')).toBe('true');

    // Nenhum callback foi re-emitido durante update programatico
    expect(callbacks.onManualChange).not.toHaveBeenCalled();

    const speedRange = shadow.querySelector('#sc-m-speed') as HTMLInputElement;
    fireEvent.input(speedRange, { target: { value: '0.79' } });
    expect(callbacks.onManualChange).toHaveBeenCalledWith({ speed: 0.79 });

    const highPassRange = shadow.querySelector('#sc-m-highpass') as HTMLInputElement;
    fireEvent.input(highPassRange, { target: { value: '350' } });
    expect(callbacks.onManualChange).toHaveBeenCalledWith({ highPassHz: 350 });

    const satRange = shadow.querySelector('#sc-m-saturation') as HTMLInputElement;
    fireEvent.input(satRange, { target: { value: '40' } });
    expect(callbacks.onManualChange).toHaveBeenCalledWith({ saturation: 0.4 });

    const resetBtn = Array.from(shadow.querySelectorAll('.sc-btn')).find(
      (btn) => btn.textContent === 'Restaurar padrão',
    ) as HTMLButtonElement;
    fireEvent.click(resetBtn);
    expect(callbacks.onReset).toHaveBeenCalledTimes(1);
  });

  it('permite arrastar o botao flutuante na vertical sem abrir a gaveta por engano', () => {
    const callbacks = createCallbacks();
    controller = new FloatingOverlayController({ callbacks, initialTopPercent: 60 });
    controller.mount();
    controller.setVisible(true);

    const shadow = controller.getShadowRoot()!;
    const trigger = shadow.querySelector('.sc-trigger') as HTMLButtonElement;

    fireEvent.pointerDown(trigger, { clientY: 400 });
    fireEvent.pointerMove(document, { clientY: 320 });
    fireEvent.pointerUp(document, { clientY: 320 });
    fireEvent.click(trigger);

    expect(controller.isOpen()).toBe(false);
    expect(trigger.style.top).not.toBe('60%');

    // Proximo clique simples sem arraste abre normalmente
    fireEvent.click(trigger);
    expect(controller.isOpen()).toBe(true);
  });

  it('exibe opcao Modo compatibilidade WebView apenas quando fornecida e dispara callback', () => {
    const callbacks = createCallbacks();
    const onCompatToggle = vi.fn();

    controller = new FloatingOverlayController({
      callbacks,
      compatMode: { enabled: false, onToggle: onCompatToggle },
    });
    controller.mount();
    controller.update(createStatus(), { visible: true });
    controller.open();

    const shadow = controller.getShadowRoot()!;
    const manualToggle = shadow.querySelector('.sc-manual-toggle') as HTMLButtonElement;
    fireEvent.click(manualToggle);

    const compatCheckbox = shadow.querySelector('#sc-m-compat') as HTMLInputElement;
    expect(compatCheckbox).not.toBeNull();
    expect(compatCheckbox.checked).toBe(false);

    fireEvent.click(compatCheckbox);
    expect(onCompatToggle).toHaveBeenCalledWith(true);
  });

  it('exibe card Personalizado, marca como Ativo em ajuste manual e expande controles ao clicar', () => {
    const callbacks = createCallbacks();
    controller = new FloatingOverlayController({ callbacks });
    controller.mount();
    controller.update(createStatus(), { visible: true });
    controller.open();

    const shadow = controller.getShadowRoot()!;
    const customCard = shadow.querySelector('[data-custom-preset="true"]') as HTMLButtonElement;
    const manualPanel = shadow.querySelector('#sc-mobile-manual-panel') as HTMLDivElement;

    expect(customCard).not.toBeNull();
    expect(customCard.getAttribute('aria-pressed')).toBe('false');
    expect(manualPanel.hidden).toBe(true);

    fireEvent.click(customCard);
    expect(manualPanel.hidden).toBe(false);
    expect(callbacks.onManualChange).toHaveBeenCalledWith({});

    controller.update(
      createStatus({
        settings: {
          ...getPresetById('slowed-reverb').settings,
          presetId: 'custom',
          enabled: true,
        },
      }),
    );

    expect(customCard.getAttribute('aria-pressed')).toBe('true');
    expect(customCard.classList.contains('sc-preset-card--active-custom')).toBe(true);
  });
  it('exibe bloco Seus salvos acima do Ajuste fino, filtra por estilo e aplica preset salvo com selo Ativo', () => {
    const savedSlowed: CustomPreset = {
      id: 'custom-slowed-noite',
      name: 'Slowed da madrugada com nome bem comprido para testar corte',
      family: 'slowed',
      createdAt: '2026-01-01T00:00:00.000Z',
      settings: { ...getPresetById('slowed-reverb').settings, speed: 0.8, presetId: 'custom' },
    };
    const savedFast: CustomPreset = {
      id: 'custom-rapido',
      name: 'Rápido limpo',
      family: 'nightcore',
      createdAt: '2026-01-02T00:00:00.000Z',
      settings: { ...getPresetById('sped-up').settings, presetId: 'custom' },
    };

    const callbacks: FloatingOverlayCallbacks = {
      ...createCallbacks(),
      onApplyCustomPreset: vi.fn(),
      onRequestCustomPresets: vi.fn(),
    };
    controller = new FloatingOverlayController({ callbacks });
    controller.setCustomPresets([savedSlowed, savedFast], null);
    controller.mount();
    controller.update(createStatus(), { visible: true });
    controller.open();
    expect(callbacks.onRequestCustomPresets).toHaveBeenCalledTimes(1);

    const shadow = controller.getShadowRoot()!;
    const savedSection = shadow.querySelector('.sc-saved') as HTMLElement;
    expect(savedSection).not.toBeNull();
    expect(savedSection.querySelector('.sc-section-title')?.textContent).toBe('Seus salvos');

    // Posicionado logo antes do Ajuste fino
    const manualBox = shadow.querySelector('.sc-manual-box') as HTMLElement;
    expect(savedSection.nextElementSibling).toBe(manualBox);

    const pills = Array.from(
      savedSection.querySelectorAll('.sc-saved-pill'),
    ) as HTMLButtonElement[];
    expect(pills.map((p) => p.textContent)).toEqual([
      'Todas',
      'Slowed',
      'Acelerados',
      'Ambiente',
    ]);

    const savedCards = () =>
      Array.from(savedSection.querySelectorAll('[data-saved-preset-id]')) as HTMLButtonElement[];
    expect(savedCards()).toHaveLength(2);
    expect(savedCards()[0]?.querySelector('.sc-preset-summary')?.textContent).toBe(
      '0.80x · Salão',
    );

    fireEvent.click(pills.find((p) => p.textContent === 'Acelerados')!);
    expect(savedCards().map((c) => c.dataset.savedPresetId)).toEqual(['custom-rapido']);
    fireEvent.click(pills.find((p) => p.textContent === 'Ambiente')!);
    expect(savedCards()).toHaveLength(0);
    expect(savedSection.querySelector('.sc-field-hint')?.textContent).toBe(
      'Nenhum preset salvo nesta categoria.',
    );
    fireEvent.click(pills.find((p) => p.textContent === 'Todas')!);

    // Aplica o preset salvo e o host confirma ajuste personalizado ativo
    fireEvent.click(savedCards()[0]!);
    expect(callbacks.onApplyCustomPreset).toHaveBeenCalledWith(savedSlowed);
    controller.update(
      createStatus({ settings: { ...savedSlowed.settings, enabled: true } }),
    );
    const activeCard = savedCards().find(
      (c) => c.dataset.savedPresetId === 'custom-slowed-noite',
    )!;
    expect(activeCard.getAttribute('aria-pressed')).toBe('true');
    const badge = activeCard.querySelector('[data-badge="active"]') as HTMLSpanElement;
    expect(badge.hidden).toBe(false);
    expect(badge.textContent).toBe('Ativo');

    // Trocar para preset oficial apaga o selo do salvo
    controller.update(createStatus({ settings: getPresetById('nightcore').settings }));
    expect(
      savedCards().every((c) => c.getAttribute('aria-pressed') === 'false'),
    ).toBe(true);
  });

  it('mostra dica quando nao ha salvos e omite o bloco quando o host nao oferece salvos', () => {
    const withSaved: FloatingOverlayCallbacks = {
      ...createCallbacks(),
      onApplyCustomPreset: vi.fn(),
    };
    controller = new FloatingOverlayController({ callbacks: withSaved });
    controller.mount();
    const hint = controller.getShadowRoot()!.querySelector('.sc-saved .sc-field-hint');
    expect(hint?.textContent).toMatch(/Nenhum preset salvo ainda/);
    controller.dispose();

    controller = new FloatingOverlayController({ callbacks: createCallbacks() });
    controller.mount();
    expect(controller.getShadowRoot()!.querySelector('.sc-saved')).toBeNull();
  });

  it('exibe botao de baixar para Minha Playlist somente quando callback e fornecido', () => {
    controller = new FloatingOverlayController({ callbacks: createCallbacks() });
    controller.mount();
    const shadowWithout = controller.getShadowRoot()!;
    expect(
      Array.from(shadowWithout.querySelectorAll('.sc-btn')).some((btn) =>
        btn.textContent?.includes('Baixar áudio p/ Minha Playlist'),
      ),
    ).toBe(false);
    controller.dispose();

    const onDownloadToPlaylist = vi.fn();
    controller = new FloatingOverlayController({
      callbacks: {
        ...createCallbacks(),
        onDownloadToPlaylist,
      },
    });
    controller.mount();
    controller.update(
      createStatus({
        platform: 'youtube-mobile',
        videoKey: 'youtube:abc123',
        trackTitle: 'Musica Ao Vivo',
      }),
      { visible: true },
    );
    controller.open();

    const shadowWith = controller.getShadowRoot()!;
    const dlBtn = Array.from(shadowWith.querySelectorAll('.sc-btn')).find((btn) =>
      btn.textContent?.includes('Baixar áudio p/ Minha Playlist'),
    ) as HTMLButtonElement;
    expect(dlBtn).toBeDefined();
    expect(dlBtn.disabled).toBe(false);
    fireEvent.click(dlBtn);
    expect(onDownloadToPlaylist).toHaveBeenCalledWith(
      window.location.href,
      'Musica Ao Vivo',
    );

    // Desabilita em plataformas nao-YouTube ou sem video ativo
    controller.update(
      createStatus({ platform: 'soundcloud', videoKey: 'soundcloud:1' }),
    );
    expect(dlBtn.disabled).toBe(true);

    // Feedback visual de download em andamento, concluido (verde) e erro
    controller.update(
      createStatus({
        platform: 'youtube-mobile',
        videoKey: 'youtube:abc123',
        trackTitle: 'Musica Ao Vivo',
      }),
    );
    controller.setDownloadState({ status: 'busy', label: 'Baixando áudio (60%)...' });
    expect(dlBtn.disabled).toBe(true);
    expect(dlBtn.classList.contains('sc-btn--download-busy')).toBe(true);
    expect(dlBtn.textContent).toBe('Baixando áudio (60%)...');

    controller.setDownloadState({ status: 'done', label: '✓ Baixado com sucesso' });
    expect(dlBtn.disabled).toBe(true);
    expect(dlBtn.classList.contains('sc-btn--download-done')).toBe(true);
    expect(dlBtn.textContent).toBe('✓ Baixado com sucesso');

    controller.setDownloadState({ status: 'error', label: 'Erro ao baixar · Tentar novamente' });
    expect(dlBtn.disabled).toBe(false);
    expect(dlBtn.classList.contains('sc-btn--download-error')).toBe(true);

    controller.setDownloadState({ status: 'idle' });
    expect(dlBtn.disabled).toBe(false);
    expect(dlBtn.textContent).toBe('Baixar áudio p/ Minha Playlist');
  });
});

describe('FloatingOverlayController · misturar com ambiente (Fase 6.3)', () => {
  let controller: FloatingOverlayController | null = null;

  afterEach(() => {
    controller?.dispose();
    controller = null;
    document.body.innerHTML = '';
  });

  it('mostra a fileira so com preset de velocidade ligado e marca a mistura ativa', () => {
    const onSelectAmbience = vi.fn();
    controller = new FloatingOverlayController({
      callbacks: { ...createCallbacks(), onSelectAmbience },
    });
    controller.mount();
    controller.update(createStatus(), { visible: true });
    controller.open();

    const shadow = controller.getShadowRoot()!;
    const row = shadow.querySelector('[aria-label="Misturar com ambiente"]') as HTMLElement;
    const badge = shadow.querySelector('[data-mix-badge]') as HTMLElement;
    expect(row.hidden).toBe(true);
    expect(row.querySelectorAll('button')).toHaveLength(13);

    controller.update(createStatus({ settings: getPresetById('lofi').settings }));
    expect(row.hidden).toBe(true);

    controller.update(createStatus({ settings: combinePresets('nightcore', 'phonk-drive') }));
    expect(row.hidden).toBe(false);
    expect(badge.hidden).toBe(false);
    expect(badge.textContent).toBe('Nightcore + Phonk');
    const phonk = row.querySelector('[data-ambience-id="phonk-drive"]') as HTMLButtonElement;
    expect(phonk.getAttribute('aria-pressed')).toBe('true');
    // o chip escolhido fica roxo de verdade (antes a regra comum .sc-tab apagava a cor)
    expect(phonk.classList.contains('sc-tab--mix-active')).toBe(true);
    const css = FLOATING_OVERLAY_CSS;
    const activeRule = css.indexOf('.sc-tab.sc-tab--mix-active');
    expect(activeRule).toBeGreaterThan(css.indexOf('.sc-tab {'));
    expect(css.slice(activeRule, css.indexOf('}', activeRule))).toContain('background: rgba(139, 92, 246');
    expect(
      (row.querySelector('[data-ambience-id="none"]') as HTMLButtonElement).getAttribute(
        'aria-pressed',
      ),
    ).toBe('false');

    fireEvent.click(row.querySelector('[data-ambience-id="underwater"]') as HTMLButtonElement);
    expect(onSelectAmbience).toHaveBeenCalledWith('underwater');
    fireEvent.click(row.querySelector('[data-ambience-id="none"]') as HTMLButtonElement);
    expect(onSelectAmbience).toHaveBeenLastCalledWith(null);

    controller.update(createStatus({ settings: getPresetById('nightcore').settings }));
    expect(badge.hidden).toBe(true);
  });

  it('sem onSelectAmbience a fileira nao existe', () => {
    controller = new FloatingOverlayController({ callbacks: createCallbacks() });
    controller.mount();
    controller.update(createStatus({ settings: getPresetById('nightcore').settings }), {
      visible: true,
    });
    expect(
      controller.getShadowRoot()!.querySelector('[aria-label="Misturar com ambiente"]'),
    ).toBeNull();
  });
});


describe('FloatingOverlayController · ate 2 ambientes (Fase 7.4)', () => {
  let controller: FloatingOverlayController | null = null;

  afterEach(() => {
    controller?.dispose();
    controller = null;
    document.body.innerHTML = '';
  });

  it('personalizado Slowed salvo e ativo mostra a fileira e o selo com o nome dele (Etapa 7.7)', () => {
    const meuSlowed: CustomPreset = {
      id: 'meu-slowed',
      name: 'Meu Slowed',
      family: 'slowed',
      createdAt: '2026-12-09T10:00:00.000Z',
      settings: { ...getPresetById('slowed-reverb').settings, presetId: 'custom', speed: 0.8 },
    };
    const mixed = toggleAmbienceForCurrent(
      { ...meuSlowed.settings, enabled: true },
      'rain',
      meuSlowed.settings,
    )!;
    controller = new FloatingOverlayController({
      callbacks: { ...createCallbacks(), onSelectAmbience: vi.fn() },
    });
    controller.setCustomPresets([meuSlowed], 'meu-slowed');
    controller.mount();
    controller.update(createStatus({ settings: mixed }), { visible: true });
    controller.open();

    const shadow = controller.getShadowRoot()!;
    const row = shadow.querySelector('[aria-label="Misturar com ambiente"]') as HTMLElement;
    expect(row.closest('[hidden]')).toBeNull();
    expect(controller.getActiveCustomPreset()?.id).toBe('meu-slowed');
    expect(
      (row.querySelector('[data-ambience-id="rain"]') as HTMLElement).getAttribute('aria-pressed'),
    ).toBe('true');
    expect((shadow.querySelector('[data-mix-badge]') as HTMLElement).textContent).toBe(
      'Meu Slowed + Chuva',
    );

    // personalizado da família Ambiente: sem fileira
    controller.setCustomPresets([{ ...meuSlowed, family: 'atmospheric' }], 'meu-slowed');
    controller.update(createStatus({ settings: { ...meuSlowed.settings, enabled: true } }), {
      visible: true,
    });
    expect(row.hidden).toBe(true);
  });

  it('marca os dois, apaga o que nao combina e nao chama o clique do chip apagado', () => {
    const onSelectAmbience = vi.fn();
    controller = new FloatingOverlayController({
      callbacks: { ...createCallbacks(), onSelectAmbience },
    });
    controller.mount();
    controller.update(
      createStatus({ settings: combinePresets('slowed-reverb', 'bass-boost', 'rain') }),
      { visible: true },
    );
    controller.open();

    const shadow = controller.getShadowRoot()!;
    const row = shadow.querySelector('[aria-label="Misturar com ambiente"]') as HTMLElement;
    const chip = (id: string) =>
      row.querySelector(`[data-ambience-id="${id}"]`) as HTMLButtonElement;
    const badge = shadow.querySelector('[data-mix-badge]') as HTMLElement;

    expect(badge.textContent).toBe('Slowed + Reverb + Bass Boosted + Chuva');
    expect(badge.title).toBe('Slowed + Reverb + Bass Boosted + Chuva');
    for (const id of ['bass-boost', 'rain']) {
      expect(chip(id).getAttribute('aria-pressed')).toBe('true');
      expect(chip(id).classList.contains('sc-tab--mix-active')).toBe(true);
    }
    // mesmo grupo continua liberado (troca); outro grupo com 2 escolhidos fica apagado
    expect(chip('storm').getAttribute('aria-disabled')).toBeNull();
    expect(chip('cassette').getAttribute('aria-disabled')).toBe('true');
    expect(chip('cassette').classList.contains('sc-tab--mix-disabled')).toBe(true);
    expect(chip('cassette').title).toContain('Máximo de 2');
    expect(FLOATING_OVERLAY_CSS).toContain('.sc-tab.sc-tab--mix-disabled');

    fireEvent.click(chip('cassette'));
    expect(onSelectAmbience).not.toHaveBeenCalled();

    // com um ambiente so, o par bloqueado mostra o motivo; ao sair do bloqueio volta a descricao
    controller.update(createStatus({ settings: combinePresets('slowed-reverb', 'bass-boost') }));
    expect(chip('vintage-radio').getAttribute('aria-disabled')).toBe('true');
    expect(chip('vintage-radio').title).toContain('Rádio Antigo');
    expect(chip('cassette').getAttribute('aria-disabled')).toBeNull();
    expect(chip('cassette').title).toBe(getPresetById('cassette').description);
  });
});

describe('FloatingOverlayController · Repetir (Fase 10)', () => {
  let controller: FloatingOverlayController | null = null;

  afterEach(() => {
    controller?.dispose();
    controller = null;
    document.body.innerHTML = '';
  });

  function mountWithLoop(status: TabMediaStatus = createStatus()) {
    const onLoopChange = vi.fn();
    const onMarkLoopPoint = vi.fn();
    controller = new FloatingOverlayController({
      callbacks: { ...createCallbacks(), onLoopChange, onMarkLoopPoint },
    });
    controller.mount();
    controller.update(status, { visible: true });
    controller.open();
    const shadow = controller.getShadowRoot()!;
    const section = shadow.querySelector('[data-loop-section]') as HTMLElement;
    const button = (name: RegExp) =>
      [...section.querySelectorAll('button')].find((b) => name.test(b.textContent ?? '')) as HTMLButtonElement;
    const input = (label: string) =>
      section.querySelector(`input[aria-label="${label} do trecho"]`) as HTMLInputElement;
    return { onLoopChange, onMarkLoopPoint, section, button, input };
  }

  it('sem os callbacks o bloco não existe', () => {
    controller = new FloatingOverlayController({ callbacks: createCallbacks() });
    controller.mount();
    controller.update(createStatus(), { visible: true });
    expect(controller.getShadowRoot()!.querySelector('[data-loop-section]')).toBeNull();
  });

  it('liga "Repetir música" e marca início e fim', () => {
    const { onLoopChange, onMarkLoopPoint, button } = mountWithLoop();
    const track = button(/Repetir música/);
    expect(track.textContent).toBe('Repetir músicaDesligado');
    expect(track.getAttribute('aria-pressed')).toBe('false');

    // fechado: só a linha "Repetir música" + "Trecho"; o toque em Trecho abre as opções
    const panelToggle = button(/^Trecho/);
    const panel = button(/Marcar início/).parentElement as HTMLElement;
    expect(panelToggle.textContent).toBe('TrechoEscolher');
    expect(panel.hidden).toBe(true);
    fireEvent.click(panelToggle);
    expect(panel.hidden).toBe(false);
    expect(panelToggle.getAttribute('aria-expanded')).toBe('true');

    fireEvent.click(track);
    expect(onLoopChange).toHaveBeenCalledWith({ repeatTrack: true, section: null, sectionActive: false });

    fireEvent.click(button(/Marcar início/));
    fireEvent.click(button(/Marcar fim/));
    expect(onMarkLoopPoint).toHaveBeenNthCalledWith(1, 'start');
    expect(onMarkLoopPoint).toHaveBeenNthCalledWith(2, 'end');
  });

  it('mostra o trecho, fica âmbar quando ligado e permite desligar e limpar', () => {
    const loop = { repeatTrack: true, section: { start: 10, end: 30 }, sectionActive: true };
    const { onLoopChange, button, input } = mountWithLoop(createStatus({ loop, duration: 200 }));

    expect(button(/Repetir música/).classList.contains('sc-btn--loop-on')).toBe(true);
    // fechado, o botão Trecho mostra o trecho ligado em âmbar
    const panelToggle = button(/^Trecho/);
    expect(panelToggle.textContent).toBe('Trecho0:10–0:30 · ligado');
    expect(panelToggle.classList.contains('sc-btn--loop-on')).toBe(true);
    expect(input('Início').value).toBe('0:10');
    expect(input('Fim').value).toBe('0:30');
    const sectionBtn = button(/Repetir trecho/);
    expect(sectionBtn.textContent).toBe('Repetir trecho: Ligado');
    expect(sectionBtn.classList.contains('sc-btn--loop-on')).toBe(true);

    fireEvent.click(sectionBtn);
    expect(onLoopChange).toHaveBeenLastCalledWith({ ...loop, sectionActive: false });

    fireEvent.click(button(/Limpar trecho/));
    expect(onLoopChange).toHaveBeenLastCalledWith({ repeatTrack: true, section: null, sectionActive: false });
  });

  it('digitar o fim ajusta o trecho; texto inválido volta ao valor de antes', () => {
    const loop = { repeatTrack: false, section: { start: 10, end: 30 }, sectionActive: true };
    const { onLoopChange, input } = mountWithLoop(createStatus({ loop, duration: 200 }));

    const end = input('Fim');
    end.value = '0:45';
    fireEvent.change(end);
    expect(onLoopChange).toHaveBeenLastCalledWith({ ...loop, section: { start: 10, end: 45 } });

    onLoopChange.mockClear();
    end.value = 'xyz';
    fireEvent.change(end);
    expect(onLoopChange).not.toHaveBeenCalled();
    expect(end.value).toBe('0:30');
  });

  it('sem vídeo tocando ou em captura de aba, os botões ficam desativados', () => {
    const { button, input } = mountWithLoop(createStatus({ hasVideoElement: false }));
    expect(button(/Repetir música/).disabled).toBe(true);
    expect(button(/Marcar início/).disabled).toBe(true);
    expect(input('Início').disabled).toBe(true);
    // sem trecho marcado, "Repetir trecho" e "Limpar" também ficam desativados
    controller!.update(createStatus());
    expect(button(/Repetir música/).disabled).toBe(false);
    expect(button(/Repetir trecho/).disabled).toBe(true);
    expect(button(/Limpar trecho/).disabled).toBe(true);
  });
});

describe('sites que refazem a página ou seguram o som (Etapa 10.9)', () => {
  afterEach(() => {
    document.body.innerHTML = '';
  });

  it('volta a colocar o botão quando o site apaga a página, sem perder o estado', () => {
    const overlay = new FloatingOverlayController({ callbacks: createCallbacks() });
    overlay.ensureAttached();
    expect(document.getElementById(FLOATING_OVERLAY_HOST_ID)).toBeNull();

    overlay.mount();
    overlay.update(createStatus(), { visible: true });
    const host = document.getElementById(FLOATING_OVERLAY_HOST_ID);
    document.body.innerHTML = '<main>site</main>';
    overlay.ensureAttached();
    expect(document.getElementById(FLOATING_OVERLAY_HOST_ID)).toBe(host);
    overlay.dispose();
  });

  it('avisa quando o site só libera velocidade e tom', () => {
    const overlay = new FloatingOverlayController({ callbacks: createCallbacks() });
    overlay.mount();
    const notice = () =>
      [
        ...document
          .getElementById(FLOATING_OVERLAY_HOST_ID)!
          .shadowRoot!.querySelectorAll<HTMLElement>('.sc-ad-banner'),
      ].find((el) => el.textContent?.includes('velocidade e tom'))!;

    overlay.update(createStatus({ platform: 'bandcamp' }), { visible: true });
    expect(notice().hidden).toBe(true);
    overlay.update(createStatus({ platform: 'bandcamp', effectsLimited: true }), {
      visible: true,
    });
    expect(notice().hidden).toBe(false);
    overlay.dispose();
  });

  it('mostra "Adicionar a uma playlist" na gaveta só após baixar e dispara callback com URL (Etapa 12.5)', () => {
    const callbacks = createCallbacks();
    const onDownloadToPlaylist = vi.fn();
    const onAddDownloadedToPlaylist = vi.fn();
    const overlay = new FloatingOverlayController({
      callbacks: {
        ...callbacks,
        onDownloadToPlaylist,
        onAddDownloadedToPlaylist,
      },
    });
    overlay.mount();
    overlay.update(createStatus(), { visible: true });
    overlay.open();

    const shadow = overlay.getShadowRoot()!;
    const addBtn = shadow.querySelector('[data-action="add-to-playlist"]') as HTMLButtonElement;
    expect(addBtn).not.toBeNull();
    expect(addBtn.hidden).toBe(true);

    overlay.setDownloadState({ status: 'busy', label: 'Baixando áudio (45%)...' });
    expect(addBtn.hidden).toBe(true);

    overlay.setDownloadState({ status: 'done', label: '✓ Baixado com sucesso' });
    expect(addBtn.hidden).toBe(false);
    expect(addBtn.disabled).toBe(false);
    fireEvent.click(addBtn);
    expect(onAddDownloadedToPlaylist).toHaveBeenCalledWith(window.location.href);

    overlay.setDownloadState({ status: 'idle' });
    expect(addBtn.hidden).toBe(true);
    overlay.dispose();
  });

  it('exibe "Guardar esta rádio" apenas no YouTube Music e mostra retorno ao salvar (Etapa 13.4)', () => {
    const callbacks = createCallbacks();
    const onSaveRadioQueue = vi.fn(() => ({ ok: true, count: 12 }));
    const overlay = new FloatingOverlayController({
      callbacks: {
        ...callbacks,
        onSaveRadioQueue,
      },
    });
    overlay.mount();
    overlay.update(createStatus({ platform: 'youtube-mobile' }), { visible: true });
    overlay.open();

    const shadow = overlay.getShadowRoot()!;
    const btn = shadow.querySelector('[data-action="save-radio-queue"]') as HTMLButtonElement;
    expect(btn).not.toBeNull();
    expect(btn.hidden).toBe(true);

    overlay.update(createStatus({ platform: 'youtube-music' }), { visible: true });
    expect(btn.hidden).toBe(false);
    expect(btn.textContent).toBe('Guardar esta rádio');

    fireEvent.click(btn);
    expect(onSaveRadioQueue).toHaveBeenCalledTimes(1);
    expect(btn.textContent).toBe('✓ Rádio guardada (12)');

    overlay.dispose();
  });

  it('separa Efeitos e Ações em abas, mostra ponto de status no download e volta para Efeitos ao reabrir (D5.2)', () => {
    const overlay = new FloatingOverlayController({
      callbacks: {
        ...createCallbacks(),
        onDownloadToPlaylist: vi.fn(),
        onLoopChange: vi.fn(),
        onMarkLoopPoint: vi.fn(),
        onStartSleepMinutes: vi.fn(),
      },
    });
    overlay.mount();
    overlay.update(createStatus(), { visible: true });
    overlay.open();

    const shadow = overlay.getShadowRoot()!;
    expect(shadow.querySelector('.sc-title')?.textContent).toBe('SlowCore');
    expect(
      shadow.querySelector('.sc-header-actions button')?.classList.contains('sc-btn--pill'),
    ).toBe(true);

    const effectsTab = shadow.querySelector('[data-drawer-tab="effects"]') as HTMLButtonElement;
    const actionsTab = shadow.querySelector('[data-drawer-tab="actions"]') as HTMLButtonElement;
    const effectsPanel = shadow.querySelector('[data-drawer-panel="effects"]') as HTMLDivElement;
    const actionsPanel = shadow.querySelector('[data-drawer-panel="actions"]') as HTMLDivElement;
    const actionsDot = shadow.querySelector('[data-actions-dot="true"]') as HTMLSpanElement;

    expect(effectsTab.getAttribute('aria-selected')).toBe('true');
    expect(actionsTab.getAttribute('aria-selected')).toBe('false');
    expect(effectsPanel.hidden).toBe(false);
    expect(actionsPanel.hidden).toBe(true);
    expect(effectsPanel.querySelector('[data-preset-id="slowed-reverb"]')).not.toBeNull();
    expect(actionsPanel.querySelector('[data-loop-section="true"]')).not.toBeNull();
    expect(actionsDot.hidden).toBe(true);

    fireEvent.click(actionsTab);
    expect(effectsTab.getAttribute('aria-selected')).toBe('false');
    expect(actionsTab.getAttribute('aria-selected')).toBe('true');
    expect(effectsPanel.hidden).toBe(true);
    expect(actionsPanel.hidden).toBe(false);

    overlay.setDownloadState({ status: 'busy', label: 'Baixando...' });
    expect(actionsDot.hidden).toBe(false);
    expect(actionsDot.classList.contains('sc-drawer-tab-dot--busy')).toBe(true);

    overlay.setDownloadState({ status: 'done', label: '✓ Baixado com sucesso' });
    expect(actionsDot.hidden).toBe(false);
    expect(actionsDot.classList.contains('sc-drawer-tab-dot--busy')).toBe(false);

    overlay.setDownloadState({ status: 'idle' });
    expect(actionsDot.hidden).toBe(true);

    overlay.close();
    overlay.open();
    expect(effectsPanel.hidden).toBe(false);
    expect(actionsPanel.hidden).toBe(true);
    expect(effectsTab.getAttribute('aria-selected')).toBe('true');

    overlay.dispose();
  });
});
