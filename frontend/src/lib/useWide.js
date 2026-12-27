import { useSyncExternalStore } from 'react';

const watch = (query) => {
  const media = () => window.matchMedia?.(query);
  const matches = () => Boolean(media()?.matches);
  const subscribe = (onChange) => {
    const list = media();
    list?.addEventListener('change', onChange);
    return () => list?.removeEventListener('change', onChange);
  };
  return () => useSyncExternalStore(subscribe, matches);
};

/** True while the window is laptop wide, the same width the laptop rules in index.css start at. */
export const useWide = watch('(min-width: 1025px)');

/** True while the window is phone wide, the same width the phone rules for the front page in index.css end at. */
export const usePhone = watch('(max-width: 740px)');
