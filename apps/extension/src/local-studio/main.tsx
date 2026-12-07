import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { LocalStudioApp } from './LocalStudioApp';
import './styles.css';

const rootElement = document.getElementById('root');
if (rootElement) {
  createRoot(rootElement).render(
    <StrictMode>
      <LocalStudioApp />
    </StrictMode>,
  );
}
