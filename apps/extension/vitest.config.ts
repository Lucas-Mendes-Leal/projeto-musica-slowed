import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

export default defineConfig({
  plugins: [react()],
  test: {
    environment: 'node',
    environmentMatchGlobs: [
      ['tests/popup/**/*.test.tsx', 'jsdom'],
      ['tests/local-studio/**/*.test.tsx', 'jsdom'],
      ['tests/compat/**/*.test.ts', 'jsdom'],
    ],
    include: ['tests/**/*.test.{ts,tsx}'],
    setupFiles: ['./tests/setup.ts'],
    testTimeout: 20000,
  },
});
