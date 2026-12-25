const PLATES = [1, 2, 3, 4, 5, 6, 7];
const PARTS = 13;

const clamp = (x, lo = 0, hi = 1) => Math.min(hi, Math.max(lo, x));

function bezier(x1, y1, x2, y2) {
  const at = (a, b, t) => ((1 - 3 * b + 3 * a) * t + (3 * b - 6 * a)) * t * t + 3 * a * t;
  return (x) => {
    if (x <= 0 || x >= 1) return clamp(x);
    let lo = 0;
    let hi = 1;
    for (let i = 0; i < 18; i++) {
      const mid = (lo + hi) / 2;
      if (at(x1, x2, mid) < x) lo = mid;
      else hi = mid;
    }
    return at(y1, y2, (lo + hi) / 2);
  };
}

const draw = bezier(0.77, 0, 0.175, 1);
const arrive = bezier(0.23, 1, 0.32, 1);
const beat = (t, delay, length, ease) => ease(clamp((t - delay) / length));
const raised = (height) => new Float32Array(PARTS).fill(height);

const lift = (t) => ({ rise: raised(beat(t, 0, 900, draw)) });

function trust(t) {
  const rise = raised(beat(t, 0, 420, draw));
  PLATES.forEach((part, i) => { rise[part] = beat(t, 200 + i * 300, 420, arrive); });
  return { rise };
}

const greet = () => ({ rise: raised(1) });

export const ACTS = {
  lift: { at: lift, length: 900 },
  trust: { at: trust, length: 2420 },
  greet: { at: greet, length: 0 },
};

export function createMotion({ at, length }) {
  let clock = 0;
  let last = 0;
  return {
    pose: () => at(clock),
    finish() { clock = length; },
    step(now) {
      const passed = last ? Math.min(now - last, 48) : 0;
      clock = Math.min(clock + passed, length);
      const moving = !last || clock < length;
      last = moving ? now : 0;
      return { frame: at(clock), moving };
    },
  };
}
