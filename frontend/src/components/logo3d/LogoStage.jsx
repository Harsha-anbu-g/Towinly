import { useLayoutEffect, useRef, useSyncExternalStore } from 'react';
import { canDraw, loadStage, stageIfReady } from './load';
import './logo3d.css';

const lessMotion = () => window.matchMedia?.('(prefers-reduced-motion: reduce)');
const prefersStill = () => Boolean(lessMotion()?.matches);
const watchStill = (changed) => {
  const query = lessMotion();
  query?.addEventListener?.('change', changed);
  return () => query?.removeEventListener?.('change', changed);
};

export default function LogoStage({ act, size, ready = true, children }) {
  const hostRef = useRef(null);
  const still = useSyncExternalStore(watchStill, prefersStill);

  useLayoutEffect(() => {
    const host = hostRef.current;
    if (!canDraw()) return undefined;
    let stop = null;
    let gone = false;
    const mount = (stage) => {
      if (gone || !stage || !ready) return;
      stop = stage.mountStage(host, { act, still });
    };
    const near = new IntersectionObserver(([entry]) => {
      if (!entry.isIntersecting) return;
      near.disconnect();
      loadStage().then(mount);
    });
    const { top, bottom } = host.getBoundingClientRect();
    if (stageIfReady() && bottom > 0 && top < window.innerHeight) mount(stageIfReady());
    else near.observe(host);
    return () => {
      gone = true;
      near.disconnect();
      stop?.();
    };
  }, [act, ready, still]);

  return (
    <span ref={hostRef} className={`logo3d logo3d--${act}`} style={{ width: size, height: size }}>
      {children}
    </span>
  );
}
