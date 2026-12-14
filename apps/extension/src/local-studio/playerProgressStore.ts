import { useSyncExternalStore } from 'react';

export interface PlayerProgressStore {
  getCurrentTime(): number;
  setCurrentTime(seconds: number): void;
  subscribe(listener: () => void): () => void;
  getSubscriberCount(): number;
}

function normalizeTime(seconds: number): number {
  return Number.isFinite(seconds) && seconds >= 0 ? seconds : 0;
}

export function createPlayerProgressStore(initialTime = 0): PlayerProgressStore {
  let currentTime = normalizeTime(initialTime);
  const listeners = new Set<() => void>();

  return {
    getCurrentTime: () => currentTime,
    setCurrentTime(seconds: number): void {
      const next = normalizeTime(seconds);
      if (Object.is(currentTime, next)) {
        return;
      }
      currentTime = next;
      for (const listener of listeners) {
        listener();
      }
    },
    subscribe(listener: () => void): () => void {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    getSubscriberCount: () => listeners.size,
  };
}

export function usePlayerCurrentTime(store: PlayerProgressStore): number {
  return useSyncExternalStore(store.subscribe, store.getCurrentTime, store.getCurrentTime);
}
