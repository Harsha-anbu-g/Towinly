import { createRenderer } from './renderer';
import { ACTS, createMotion } from './motion';

const WHOLE = 0.95;

function paintWith(gl, css) {
  try {
    return createRenderer(gl, { line: css.getPropertyValue('--logo-green'), fill: css.getPropertyValue('--logo3d-fill') });
  } catch {
    return null;
  }
}

export function mountStage(host, { act, still = false }) {
  const canvas = document.createElement('canvas');
  const gl = canvas.getContext('webgl', { alpha: true, antialias: true, powerPreference: 'low-power' });
  const paint = gl && paintWith(gl, getComputedStyle(host));
  if (!paint) return null;

  const motion = createMotion(ACTS[act]);
  const over = new AbortController();
  const on = (target, name, run) => target.addEventListener(name, run, { signal: over.signal, passive: true });
  let ticket = 0;
  let onScreen = false;
  let started = still;

  const fit = () => {
    const side = Math.round(host.clientWidth * Math.min(window.devicePixelRatio || 1, 2));
    if (canvas.width !== side) canvas.width = canvas.height = side;
  };
  const show = (frame) => paint(frame, { width: canvas.width, height: canvas.height });
  const tick = (now) => {
    ticket = 0;
    const { frame, moving } = motion.step(now);
    show(frame);
    if (moving) wake();
  };
  const wake = () => {
    if (!ticket && started && onScreen && !document.hidden) ticket = requestAnimationFrame(tick);
  };
  const watcher = new IntersectionObserver((entries) => {
    const seen = entries.at(-1);
    onScreen = seen.isIntersecting;
    if (!started && seen.intersectionRatio >= WHOLE) {
      started = true;
      host.classList.add('is-playing');
    }
    wake();
  }, { threshold: [0, WHOLE] });
  const stop = () => {
    over.abort();
    watcher.disconnect();
    cancelAnimationFrame(ticket);
    canvas.remove();
    host.classList.remove('is-solid', 'is-playing');
    gl.getExtension('WEBGL_lose_context')?.loseContext();
  };

  if (still) motion.finish();
  fit();
  show(motion.pose());
  canvas.setAttribute('aria-hidden', 'true');
  host.append(canvas);
  host.classList.add('is-solid');

  on(canvas, 'webglcontextlost', stop);
  on(window, 'resize', () => { fit(); show(motion.pose()); });
  if (still) return stop;

  watcher.observe(host);
  on(document, 'visibilitychange', wake);
  return stop;
}
