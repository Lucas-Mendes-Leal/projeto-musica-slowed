import '@testing-library/jest-dom/vitest';
import { cleanup, configure } from '@testing-library/react';
import { afterEach } from 'vitest';

// com todos os arquivos rodando juntos, montar a tela pode passar do 1 s padrão
configure({ asyncUtilTimeout: 5000 });

afterEach(() => {
  cleanup();
});
