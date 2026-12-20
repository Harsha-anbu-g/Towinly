import { useEffect, useRef, useState } from 'react';
import TortoiseMark from './TortoiseMark';
import { tr } from '../i18n';

// The journey line on the landing page, stood upright on the right edge. The
// tortoise stays in the vertical middle of the screen (owner call 2026-12-20)
// and the line slides up under it as the page scrolls, so it walks the line
// in step with the reader: walked part (blue) above it, the rest below. One stop per part of the page
// (hero + story sections); a stop is tappable and scrolls to its part.
//
// Walked line + tortoise are written straight to styles every frame (no
// transitions, so they track the finger). The legs waddle with distance
// travelled and settle when scrolling stops; the head faces the way it walks
// and turns to face you on arrival. Reduced-motion visitors get the glide
// without the waddle, and instant turns.

// Leg paths of the head-up mark: [selector, pivot at the shell, gait pair].
// Diagonal pairs swing in antiphase, the way a tortoise actually walks.
const LEGS = [
  ['.tm-leg-tl', 'bottom right', 1],
  ['.tm-leg-br', 'top left', 1],
  ['.tm-leg-tr', 'bottom left', -1],
  ['.tm-leg-bl', 'top right', -1],
];
const ARRIVED_AT = 0.985; // progress that counts as standing on the last stop
const STEP_DEG = 16;      // leg swing at full stride
const SETTLE = 0.82;      // per-frame decay of the stride once scrolling stops

const prefersReduced = () =>
  typeof window !== 'undefined' && !!window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;

/**
 * @param {{ scrollerRef: {current: HTMLElement|null}, partsRef: {current: HTMLElement[]}, count: number }} props
 *   scrollerRef: the element that scrolls; partsRef: the page parts, in order;
 *   count: how many parts (one stop each).
 */
export default function LandingTrail({ scrollerRef, partsRef, count }) {
  const [current, setCurrent] = useState(0);
  const [arrived, setArrived] = useState(false);
  const [stops, setStops] = useState(() => Array.from({ length: count }, (_, i) => i / Math.max(1, count - 1)));
  const walkedRef = useRef(null);
  const trackRef = useRef(null);
  const flipRef = useRef(null);
  const walk = useRef({ primed: false, lastP: 0, phase: 0, amp: 0, raf: 0, dir: 1, legs: null, face: '', arrived: false, reduced: prefersReduced() });

  useEffect(() => {
    const sc = scrollerRef.current;
    if (!sc) return undefined;
    const w = walk.current;
    let pending = false;

    // Where each part starts, as a share of the whole scroll, so the tortoise
    // stands exactly on a stop when its part reaches the top.
    const measure = () => {
      const range = sc.scrollHeight - sc.clientHeight;
      const parts = partsRef.current.filter(Boolean);
      if (range <= 0 || parts.length === 0) return;
      const marginTop = parseFloat(getComputedStyle(parts[0]).scrollMarginTop) || 0;
      setStops(parts.map((el, i) => (i === 0 ? 0 : Math.min(1, Math.max(0, (el.offsetTop - marginTop) / range)))));
    };

    const legs = () => {
      if (w.legs && w.legs[0].el.isConnected) return w.legs;
      const root = flipRef.current;
      if (!root) return null;
      const found = LEGS.map(([sel, origin, sign]) => {
        const el = root.querySelector(sel);
        if (!el) return null;
        el.style.transformBox = 'fill-box';
        el.style.transformOrigin = origin;
        return { el, sign };
      }).filter(Boolean);
      w.legs = found.length ? found : null;
      return w.legs;
    };

    // Its own little loop: swings the legs, decays the stride, and stops
    // itself once the legs are back in their drawn pose.
    const waddle = () => {
      const ls = legs();
      if (!ls) { w.amp = 0; w.raf = 0; return; }
      w.amp *= SETTLE;
      if (w.amp < 0.04) {
        w.amp = 0;
        w.raf = 0;
        ls.forEach(({ el }) => { el.style.transform = 'rotate(0deg)'; });
        return;
      }
      const deg = Math.sin(w.phase * Math.PI * 2) * STEP_DEG * w.amp;
      ls.forEach(({ el, sign }) => { el.style.transform = `rotate(${(deg * sign).toFixed(2)}deg)`; });
      w.raf = requestAnimationFrame(waddle);
    };

    // The one place the facing is written: head-up on arrival, otherwise the
    // way it is walking (down = 180deg, up = 0deg).
    const face = () => {
      const el = flipRef.current;
      if (!el) return;
      const next = w.arrived || w.dir !== 1 ? 'rotate(0deg)' : 'rotate(180deg)';
      if (next === w.face) return;
      w.face = next;
      if (w.reduced) el.style.transition = 'none';
      el.style.transform = next;
    };

    const paint = () => {
      pending = false;
      const range = sc.scrollHeight - sc.clientHeight;
      const p = range > 0 ? Math.min(1, Math.max(0, sc.scrollTop / range)) : 0;
      if (!w.primed) { w.primed = true; w.lastP = p; }
      const dp = p - w.lastP;
      w.lastP = p;
      w.arrived = p >= ARRIVED_AT;
      setArrived(w.arrived);
      if (!w.reduced && Math.abs(dp) > 0.00005) {
        w.phase += Math.min(0.12, Math.abs(dp) * (count - 1) * 3); // ~3 steps per part
        w.amp = 1;
        w.dir = dp > 0 ? 1 : -1;
        if (!w.raf) w.raf = requestAnimationFrame(waddle);
      } else if (Math.abs(dp) > 0.00005) {
        w.dir = dp > 0 ? 1 : -1;
      }
      face();
      if (walkedRef.current) walkedRef.current.style.transform = `scaleY(${p})`;
      // the track's point p always sits under the tortoise, at the middle
      if (trackRef.current) trackRef.current.style.transform = `translateY(${(0.5 - p) * 100}%)`;
      const mid = sc.scrollTop + sc.clientHeight / 2;
      let active = 0;
      partsRef.current.forEach((el, i) => { if (el && el.offsetTop <= mid) active = i; });
      setCurrent(w.arrived ? count - 1 : active);
    };

    const onScroll = () => {
      if (pending) return;
      pending = true;
      requestAnimationFrame(paint);
    };

    const mq = window.matchMedia?.('(prefers-reduced-motion: reduce)');
    const onMotion = () => { w.reduced = !!mq?.matches; if (w.reduced) w.amp = 0; };

    measure();
    paint();
    sc.addEventListener('scroll', onScroll, { passive: true });
    window.addEventListener('resize', measure);
    mq?.addEventListener?.('change', onMotion);
    const ro = typeof ResizeObserver !== 'undefined' ? new ResizeObserver(measure) : null;
    ro?.observe(sc.firstElementChild || sc);
    return () => {
      sc.removeEventListener('scroll', onScroll);
      window.removeEventListener('resize', measure);
      mq?.removeEventListener?.('change', onMotion);
      ro?.disconnect();
      if (w.raf) cancelAnimationFrame(w.raf);
      w.raf = 0;
    };
  }, [scrollerRef, partsRef, count]);

  const jump = (i) => {
    partsRef.current[i]?.scrollIntoView({ behavior: prefersReduced() ? 'auto' : 'smooth', block: 'start' });
  };

  return (
    <div className="landing-trail">
      <div ref={trackRef} className="landing-trail-track">
        {/* the full path, then the part already walked (scaleY from the top) */}
        <div className="landing-trail-line" style={{ background: 'var(--dot-idle)' }} />
        <div ref={walkedRef} className="landing-trail-line" style={{
          background: 'var(--blue)', transform: 'scaleY(0)', transformOrigin: 'top center', willChange: 'transform',
        }} />
        {stops.map((at, i) => (
          <button
            key={i}
            type="button"
            onClick={() => jump(i)}
            aria-label={tr('Go to page {n}', { n: i + 1 })}
            aria-current={i === current ? 'step' : undefined}
            className="landing-trail-stop"
            style={{ top: `${at * 100}%` }}
          >
            {/* the stop the tortoise stands on fades out under it */}
            <span style={{ opacity: i === current ? 0 : 1 }} />
          </button>
        ))}
        {/* arrival: the last stop blooms green (green = achieved) */}
        {arrived && <span aria-hidden="true" className="arrive-bloom landing-trail-bloom" />}
      </div>
      {/* the tortoise, pinned to the middle: the flipper turns the head, the
          mark's leg paths do the walking */}
      <div ref={flipRef} className="landing-trail-flip">
        <TortoiseMark size={32} className="tortoise-lit" />
      </div>
    </div>
  );
}
