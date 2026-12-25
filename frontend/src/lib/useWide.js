import { useSyncExternalStore } from 'react';

const laptop = () => window.matchMedia?.('(min-width: 1025px)');

function subscribe(onChange) {
  const media = laptop();
  media?.addEventListener('change', onChange);
  return () => media?.removeEventListener('change', onChange);
}

/** True while the window is laptop wide, the same width the laptop rules in index.css start at. */
export function useWide() {
  return useSyncExternalStore(subscribe, () => Boolean(laptop()?.matches));
}
