export const FLOATING_OVERLAY_CSS = `
:host {
  all: initial;
  font-family: system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif;
  color-scheme: dark;
}

*,
*::before,
*::after {
  box-sizing: border-box;
}

[hidden] {
  display: none !important;
}

.sc-root {
  font-family: system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif;
  color: #f3f4f6;
  line-height: 1.35;
}

.sc-trigger {
  position: fixed;
  right: 0;
  top: 62%;
  z-index: 2147483647;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 48px;
  padding: 10px 12px 10px 11px;
  border: 1px solid #262b3a;
  border-right: none;
  border-radius: 14px 0 0 14px;
  background: rgba(22, 26, 36, 0.94);
  color: #e5e7eb;
  font-family: inherit;
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.01em;
  box-shadow: -4px 6px 20px rgba(0, 0, 0, 0.48);
  cursor: pointer;
  touch-action: none;
  user-select: none;
  -webkit-tap-highlight-color: transparent;
  transition: background-color 0.16s ease, border-color 0.16s ease, transform 0.16s ease;
}

.sc-trigger--active {
  border-color: rgba(139, 92, 246, 0.78);
  background: rgba(34, 24, 62, 0.96);
  color: #f5f3ff;
}

.sc-trigger:hover {
  border-color: #8b5cf6;
  background: #1c212e;
}

.sc-trigger:focus-visible,
.sc-btn:focus-visible,
.sc-tab:focus-visible,
.sc-preset-card:focus-visible,
.sc-manual-toggle:focus-visible,
.sc-select:focus-visible,
.sc-checkbox:focus-visible {
  outline: 2px solid #8b5cf6;
  outline-offset: 2px;
}

.sc-trigger-icon {
  width: 16px;
  height: 16px;
  color: #a78bfa;
  flex-shrink: 0;
}

.sc-backdrop {
  position: fixed;
  inset: 0;
  z-index: 2147483646;
  background: rgba(6, 8, 12, 0.56);
  backdrop-filter: blur(2px);
}

.sc-drawer {
  position: fixed;
  top: 0;
  right: 0;
  z-index: 2147483647;
  display: flex;
  flex-direction: column;
  width: min(340px, 88vw);
  height: 100dvh;
  max-height: 100vh;
  background: #0e1016;
  color: #f3f4f6;
  border-left: 1px solid #262b3a;
  border-radius: 20px 0 0 20px;
  overflow: hidden;
  box-shadow: -12px 0 36px rgba(0, 0, 0, 0.58);
  transform: translateX(0);
  transition: transform 0.2s cubic-bezier(0.22, 1, 0.36, 1);
}

.sc-drawer--closed {
  transform: translateX(100%);
  pointer-events: none;
}

.sc-drawer-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 12px 14px;
  border-bottom: 1px solid #262b3a;
  background: rgba(22, 26, 36, 0.94);
}

.sc-brand {
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 0;
  flex: 1;
}

.sc-brand-badge {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border-radius: 8px;
  background: rgba(139, 92, 246, 0.18);
  border: 1px solid rgba(139, 92, 246, 0.42);
  color: #c4b5fd;
  flex-shrink: 0;
}

.sc-brand-text {
  min-width: 0;
  flex: 1;
}

.sc-title {
  margin: 0;
  font-size: 14px;
  font-weight: 700;
  color: #f9fafb;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.sc-subtitle {
  margin: 2px 0 0;
  font-size: 11px;
  color: #9ca3af;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.sc-header-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}

.sc-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  min-height: 40px;
  padding: 8px 11px;
  border-radius: 14px;
  border: 1px solid #262b3a;
  background: #161a24;
  color: #e5e7eb;
  font-family: inherit;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  -webkit-tap-highlight-color: transparent;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}

.sc-btn--pill {
  border-radius: 999px;
  min-height: 36px;
  padding: 6px 12px;
  font-weight: 700;
}

.sc-btn:hover:not(:disabled) {
  border-color: rgba(139, 92, 246, 0.65);
  background: #1c212e;
  color: #ffffff;
}

.sc-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.sc-btn--power-on {
  border-color: #a78bfa;
  background: #8b5cf6;
  color: #ffffff;
}

.sc-btn--remember-on {
  border-color: rgba(251, 191, 36, 0.65);
  background: rgba(245, 158, 11, 0.16);
  color: #fef3c7;
}

.sc-btn--download-busy {
  border-color: rgba(139, 92, 246, 0.75);
  background: rgba(139, 92, 246, 0.2);
  color: #ede9fe;
}

.sc-btn--download-busy:disabled {
  opacity: 0.92;
  cursor: wait;
}

.sc-btn--download-done {
  border-color: rgba(16, 185, 129, 0.75);
  background: rgba(16, 185, 129, 0.22);
  color: #d1fae5;
}

.sc-btn--download-done:disabled {
  opacity: 0.96;
  cursor: default;
}

.sc-btn--download-error {
  border-color: rgba(244, 63, 94, 0.65);
  background: rgba(244, 63, 94, 0.16);
  color: #ffe4e6;
}

.sc-btn--playlist-add {
  border-color: rgba(139, 92, 246, 0.7);
  background: rgba(139, 92, 246, 0.2);
  color: #ede9fe;
  min-height: 44px;
}

.sc-btn--playlist-add[hidden] {
  display: none;
}

.sc-btn--icon {
  width: 40px;
  padding: 0;
}

.sc-body {
  flex: 1;
  overflow-y: auto;
  overscroll-behavior: contain;
  padding: 12px 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.sc-drawer-tabs {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 4px;
  padding: 4px;
  border-radius: 16px;
  border: 1px solid #262b3a;
  background: #161a24;
}

.sc-drawer-tab {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  min-height: 36px;
  padding: 6px 10px;
  border-radius: 12px;
  border: 1px solid transparent;
  background: transparent;
  color: #9ca3af;
  font-family: inherit;
  font-size: 12px;
  font-weight: 700;
  cursor: pointer;
  -webkit-tap-highlight-color: transparent;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}

.sc-drawer-tab--active {
  border-color: rgba(139, 92, 246, 0.72);
  background: #8b5cf6;
  color: #ffffff;
}

.sc-drawer-tab-dot {
  width: 7px;
  height: 7px;
  border-radius: 9999px;
  background: #34d399;
  flex-shrink: 0;
}

.sc-drawer-tab-dot[hidden] {
  display: none;
}

.sc-drawer-tab-dot--busy {
  background: #06b6d4;
}

.sc-drawer-panel {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.sc-drawer-panel[hidden] {
  display: none;
}

.sc-ad-banner {
  border-radius: 10px;
  border: 1px solid rgba(245, 158, 11, 0.45);
  background: rgba(245, 158, 11, 0.12);
  color: #fde68a;
  padding: 9px 11px;
  font-size: 12px;
  font-weight: 500;
}

.sc-quick-actions {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.sc-quick-actions .sc-btn {
  min-height: 42px;
  padding: 8px 10px;
  font-size: 12px;
}

.sc-btn--loop-on {
  border-color: rgba(251, 191, 36, 0.8);
  background: rgba(245, 158, 11, 0.16);
  color: #fef3c7;
}

.sc-loop {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sc-loop .sc-btn {
  min-height: 44px;
}

.sc-loop-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.sc-btn.sc-loop-main {
  flex-direction: column;
  align-items: flex-start;
  justify-content: center;
  gap: 1px;
  text-align: left;
}

.sc-loop-name {
  font-size: 12px;
  font-weight: 700;
}

.sc-loop-state {
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 10px;
  font-weight: 500;
  opacity: 0.8;
  font-variant-numeric: tabular-nums;
}

.sc-loop-grid[hidden] {
  display: none;
}

.sc-loop-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.sc-loop-time {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 11px;
  color: #9ca3af;
}

.sc-loop-input {
  min-height: 44px;
  box-sizing: border-box;
  width: 100%;
  padding: 0 10px;
  border-radius: 10px;
  border: 1px solid #262b3a;
  background: #0e1016;
  color: #f3f4f6;
  font-family: inherit;
  font-size: 15px;
  font-variant-numeric: tabular-nums;
}

.sc-loop-input::placeholder {
  color: #4b5563;
}

.sc-loop-input:focus-visible {
  outline: 2px solid #8b5cf6;
  outline-offset: 1px;
}

.sc-loop-input:disabled {
  opacity: 0.45;
}

.sc-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.sc-section-title {
  margin: 0;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.06em;
  text-transform: uppercase;
  color: #9ca3af;
}

.sc-custom-pill {
  border-radius: 9999px;
  border: 1px solid rgba(217, 70, 239, 0.45);
  background: rgba(217, 70, 239, 0.14);
  color: #f5d0fe;
  padding: 2px 8px;
  font-size: 10px;
  font-weight: 600;
}

.sc-mix {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: 10px;
  padding: 8px;
  border-radius: 12px;
  border: 1px solid #262b3a;
  background: rgba(15, 18, 26, 0.6);
}

.sc-mix[hidden] {
  display: none;
}

.sc-mix-title {
  margin: 0;
  font-size: 11px;
  font-weight: 600;
  color: #d1d5db;
}

.sc-mix-pill {
  max-width: 210px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  border-radius: 9999px;
  border: 1px solid rgba(129, 140, 248, 0.4);
  background: rgba(99, 102, 241, 0.15);
  color: #e0e7ff;
  padding: 2px 8px;
  font-size: 10px;
  font-weight: 600;
}

.sc-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.sc-tab {
  min-height: 36px;
  padding: 6px 12px;
  border-radius: 999px;
  border: 1px solid #262b3a;
  background: #161a24;
  color: #9ca3af;
  font-family: inherit;
  font-size: 11px;
  font-weight: 600;
  cursor: pointer;
  -webkit-tap-highlight-color: transparent;
}

.sc-tab--active {
  border-color: rgba(139, 92, 246, 0.72);
  background: rgba(139, 92, 246, 0.2);
  color: #ede9fe;
}

/* Ambiente escolhido na fileira "Misturar com ambiente" (roxo igual ao popup). Fica depois de
   .sc-tab e com seletor mais forte: antes a regra comum apagava a cor e o chip seguia preto. */
.sc-tab.sc-tab--mix-active {
  border-color: rgba(139, 92, 246, 0.72);
  background: rgba(139, 92, 246, 0.2);
  color: #ede9fe;
}

/* Fase 7: ambiente que não combina com os escolhidos (ou já tem 2): apagado, motivo no título */
.sc-tab.sc-tab--mix-disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.sc-saved {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sc-saved-count {
  min-width: 22px;
  border-radius: 9999px;
  border: 1px solid #262b3a;
  padding: 1px 7px;
  font-size: 10px;
  font-weight: 700;
  text-align: center;
  color: #a78bfa;
}

.sc-saved-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.sc-saved-pill {
  min-height: 44px;
  padding: 6px 14px;
  border-radius: 999px;
  border: 1px solid #262b3a;
  background: #161a24;
  color: #9ca3af;
  font-family: inherit;
  font-size: 11px;
  font-weight: 600;
  cursor: pointer;
  -webkit-tap-highlight-color: transparent;
}

.sc-saved-pill--active {
  border-color: rgba(139, 92, 246, 0.72);
  background: rgba(139, 92, 246, 0.2);
  color: #ede9fe;
}

.sc-saved-pill:focus-visible {
  outline: 2px solid #8b5cf6;
  outline-offset: 2px;
}

.sc-saved-name {
  min-width: 0;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.sc-preset-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.sc-preset-card {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  justify-content: center;
  gap: 4px;
  min-height: 56px;
  padding: 9px 10px;
  border-radius: 12px;
  border: 1px solid #262b3a;
  background: #161a24;
  color: #e5e7eb;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  -webkit-tap-highlight-color: transparent;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.sc-preset-card:hover {
  border-color: #4b5563;
  background: #1c212e;
}

.sc-preset-card--active-neutral {
  border-color: #94a3b8;
  background: rgba(148, 163, 184, 0.16);
}

.sc-preset-card--active-slowed {
  border-color: #8b5cf6;
  background: rgba(139, 92, 246, 0.18);
}

.sc-preset-card--active-nightcore {
  border-color: #22d3ee;
  background: rgba(6, 182, 212, 0.16);
}

.sc-preset-card--active-atmospheric {
  border-color: #818cf8;
  background: rgba(99, 102, 241, 0.18);
}

.sc-preset-card--active-custom {
  border-color: #e879f9;
  background: rgba(217, 70, 239, 0.18);
}

.sc-preset-top {
  display: flex;
  width: 100%;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 3px 6px;
}

.sc-preset-name {
  font-size: 12px;
  font-weight: 700;
  line-height: 1.2;
  color: #f3f4f6;
}

.sc-preset-badge {
  border-radius: 5px;
  padding: 1px 6px;
  font-size: 10px;
  font-weight: 700;
  background: rgba(139, 92, 246, 0.28);
  color: #ede9fe;
}

.sc-preset-card--active-nightcore .sc-preset-badge {
  background: rgba(6, 182, 212, 0.28);
  color: #cffafe;
}

.sc-preset-card--active-atmospheric .sc-preset-badge {
  background: rgba(99, 102, 241, 0.28);
  color: #e0e7ff;
}

.sc-preset-card--active-custom .sc-preset-badge {
  background: rgba(217, 70, 239, 0.28);
  color: #fae8ff;
}

.sc-preset-card--active-neutral .sc-preset-badge {
  background: rgba(148, 163, 184, 0.26);
  color: #e2e8f0;
}

.sc-preset-summary {
  font-size: 11px;
  color: #9ca3af;
}

.sc-manual-box {
  border-radius: 12px;
  border: 1px solid #262b3a;
  background: #161a24;
  overflow: hidden;
}

.sc-manual-toggle {
  display: flex;
  width: 100%;
  min-height: 44px;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 10px 12px;
  border: none;
  background: transparent;
  color: #f3f4f6;
  font-family: inherit;
  font-size: 12px;
  font-weight: 700;
  text-align: left;
  cursor: pointer;
}

.sc-manual-toggle:hover {
  background: #1c212e;
}

.sc-manual-meta {
  font-size: 11px;
  font-weight: 500;
  color: #9ca3af;
}

.sc-manual-panel {
  border-top: 1px solid #262b3a;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 11px;
}

.sc-field {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.sc-field-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
}

.sc-field-label {
  font-weight: 600;
  color: #e5e7eb;
}

.sc-field-value {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 11px;
  color: #c4b5fd;
}

.sc-grid-2 {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.sc-range {
  -webkit-appearance: none;
  appearance: none;
  width: 100%;
  height: 7px;
  border-radius: 9999px;
  background: #262b3a;
  cursor: pointer;
  margin: 4px 0;
}

.sc-range::-webkit-slider-thumb {
  -webkit-appearance: none;
  appearance: none;
  width: 20px;
  height: 20px;
  border-radius: 9999px;
  background: #8b5cf6;
  border: 2px solid #f3f4f6;
  cursor: pointer;
}

.sc-range:focus-visible {
  outline: 2px solid #8b5cf6;
  outline-offset: 4px;
}

.sc-range:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.sc-select {
  width: 100%;
  min-height: 38px;
  border-radius: 8px;
  border: 1px solid #262b3a;
  background: #0e1016;
  color: #f3f4f6;
  padding: 6px 8px;
  font-family: inherit;
  font-size: 12px;
}

.sc-check-row {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 36px;
  font-size: 12px;
  font-weight: 600;
  color: #e5e7eb;
  cursor: pointer;
}

.sc-checkbox {
  width: 17px;
  height: 17px;
  accent-color: #8b5cf6;
  cursor: pointer;
}

.sc-field-hint {
  margin: -2px 0 0 25px;
  font-size: 11px;
  color: #9ca3af;
}

.sc-manual-actions {
  display: flex;
  justify-content: flex-end;
  padding-top: 2px;
}

.sc-sleep-panel[hidden] {
  display: none;
}

.sc-sleep-panel {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sc-sleep-presets {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 6px;
}

.sc-sleep-custom {
  display: flex;
  gap: 6px;
  align-items: center;
}

.sc-sleep-custom .sc-loop-input {
  flex: 1;
}

.sc-footer {
  border-top: 1px solid #262b3a;
  background: rgba(22, 26, 36, 0.85);
  padding: 9px 14px;
  font-size: 11px;
  color: #9ca3af;
  display: flex;
  align-items: center;
  gap: 6px;
}

.sc-footer-dot {
  width: 7px;
  height: 7px;
  border-radius: 9999px;
  background: #34d399;
  flex-shrink: 0;
}

@media (prefers-reduced-motion: reduce) {
  .sc-trigger,
  .sc-drawer,
  .sc-drawer-tab,
  .sc-btn,
  .sc-preset-card {
    transition: none;
  }
}
`;
