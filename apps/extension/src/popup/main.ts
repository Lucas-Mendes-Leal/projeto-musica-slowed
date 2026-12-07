import { getPresetById, type OfficialPresetId } from '@slowcore/audio-presets';
import type {
  BackgroundMessage,
  StateAndTabResponse,
} from '../shared/messages.js';

const statusEl = document.getElementById('status');
const toggleBtn = document.getElementById('toggle-btn');
const presetButtons = Array.from(
  document.querySelectorAll<HTMLButtonElement>('button[data-preset]'),
);

async function sendBackground(
  message: BackgroundMessage,
): Promise<StateAndTabResponse> {
  return (await chrome.runtime.sendMessage(message)) as StateAndTabResponse;
}

function render(response: StateAndTabResponse): void {
  const { state, tabStatus } = response;
  const current = tabStatus.supported ? tabStatus.settings : state.activeSettings;

  if (statusEl) {
    if (!tabStatus.supported) {
      statusEl.textContent =
        'Abra uma aba do YouTube ou YouTube Music para aplicar efeitos ao vivo.';
    } else if (tabStatus.adPlaying) {
      statusEl.textContent = 'Anúncio em reprodução (efeito pausado temporariamente).';
    } else {
      const title = tabStatus.trackTitle ?? 'Vídeo conectado';
      const stateLabel = current.enabled ? `${current.speed.toFixed(2)}x` : 'Desligado';
      statusEl.textContent = `${title} · ${stateLabel}`;
    }
  }

  for (const button of presetButtons) {
    const id = button.dataset.preset;
    const isActive =
      id === 'normal'
        ? !current.enabled || current.presetId === 'normal'
        : current.enabled && current.presetId === id;
    button.classList.toggle('active', isActive);
  }
}

for (const button of presetButtons) {
  button.addEventListener('click', () => {
    const presetId = button.dataset.preset as OfficialPresetId | undefined;
    if (!presetId) return;
    const settings = getPresetById(presetId).settings;
    void sendBackground({ type: 'SET_GLOBAL_SETTINGS', settings }).then(render);
  });
}

toggleBtn?.addEventListener('click', () => {
  void sendBackground({ type: 'TOGGLE_ACTIVE_TAB' }).then(render);
});

void sendBackground({ type: 'GET_STATE' }).then(render);
