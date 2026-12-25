import { createRenderer } from './renderer';
import { ACTS, createMotion } from './motion';

const REACH = 1.4;
const WHOLE = 0.95;
const TAP = { move: 8, ms: 400 };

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
  let grip = null;

  const fit = () => {
    const side = Math.round(host.clientWidth * REACH * Math.min(window.devicePixelRatio || 1, 2));
    if (canvas.width !== side) canvas.width = canvas.height = side;
  };
  const show = (frame) => paint(frame, { width: canvas.width, height: canvas.height, scale: 1 / REACH });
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
  on(host, 'pointerdown', (e) => {
    if (e.isPrimary && !e.button && !e.ctrlKey) grip = { id: e.pointerId, x: e.clientX, y: e.clientY, at: e.timeStamp };
  });
  on(window, 'pointermove', (e) => {
    if (e.pointerId !== grip?.id) return;
    if (!e.buttons) { grip = null; return; }
    motion.spin((e.clientX - grip.x) / host.clientWidth);
    wake();
  });
  const release = (e) => {
    if (e.pointerId !== grip?.id) return;
    const tapped = e.type === 'pointerup' && Math.hypot(e.clientX - grip.x, e.clientY - grip.y) < TAP.move && e.timeStamp - grip.at < TAP.ms;
    grip = null;
    if (tapped) motion.hide();
    motion.home();
    wake();
  };
  on(window, 'pointerup', release);
  on(window, 'pointercancel', release);
  return stop;
}
