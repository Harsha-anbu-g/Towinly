import { CELLS, DRAW } from '../../src/components/tortoiseMarkPaths.js';

const MIDDLE = { x: 625, y: 634 };
const PATHS = Object.fromEntries([...DRAW, ...CELLS]);
const CURVE_STEPS = 10;
const REACH = 60;

export const HALF_STROKE = 13.5;

export const clamp = (x, lo, hi) => Math.min(hi, Math.max(lo, x));
export const sub = (a, b) => [a[0] - b[0], a[1] - b[1]];
export const len = (a) => Math.hypot(a[0], a[1]);
export const blend = (a, b, t) => [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t];
export const pathLength = (line) => line.reduce((sum, p, i) => (i ? sum + len(sub(p, line[i - 1])) : 0), 0);
export const midX = (line) => line[Math.floor(line.length / 2)][0];

export function smooth(from, to, x) {
  const t = clamp((x - from) / (to - from), 0, 1);
  return t * t * (3 - 2 * t);
}

export function area(ring) {
  let sum = 0;
  ring.forEach((p, i) => {
    const q = ring[(i + 1) % ring.length];
    sum += p[0] * q[1] - q[0] * p[1];
  });
  return sum / 2;
}

function curves(d) {
  const tokens = d.match(/[A-Za-z]|-?\d*\.?\d+(?:e-?\d+)?/g);
  const at = (x, y) => [x - MIDDLE.x, MIDDLE.y - y];
  const found = [];
  let pen = null;
  let command = '';
  for (let i = 0; i < tokens.length;) {
    if (/[A-Za-z]/.test(tokens[i])) command = tokens[i++];
    if (command === 'Z') break;
    const count = command === 'M' ? 2 : 6;
    const n = tokens.slice(i, i + count).map(Number);
    i += count;
    const end = at(...n.slice(-2));
    if (command === 'C') found.push([pen, at(n[0], n[1]), at(n[2], n[3]), end]);
    pen = end;
  }
  return found;
}

function onCurve([a, b, c, d], s) {
  const r = 1 - s;
  return [0, 1].map((k) => r * r * r * a[k] + 3 * r * r * s * b[k] + 3 * r * s * s * c[k] + s * s * s * d[k]);
}

export function apartBy(points, gap) {
  const kept = [points[0]];
  points.slice(1).forEach((p) => { if (len(sub(p, kept[kept.length - 1])) > gap) kept.push(p); });
  return kept;
}

export function drawnLine(id) {
  const all = curves(PATHS[id]);
  const points = [all[0][0]];
  all.forEach((curve) => { for (let k = 1; k <= CURVE_STEPS; k++) points.push(onCurve(curve, k / CURVE_STEPS)); });
  return apartBy(points, 0.02);
}

function drawnRing(id) {
  const line = drawnLine(id);
  const ring = len(sub(line[0], line[line.length - 1])) > 0.02 ? line : line.slice(0, -1);
  return area(ring) < 0 ? ring.reverse() : ring;
}

function sharpTurns(ring, degrees) {
  const n = ring.length;
  const heading = (i, j) => {
    const v = sub(ring[j], ring[i]);
    const l = len(v);
    return [v[0] / l, v[1] / l];
  };
  return ring.map((_, i) => i).filter((i) => {
    const a = heading((i - 1 + n) % n, i);
    const b = heading(i, (i + 1) % n);
    return Math.abs(Math.atan2(a[0] * b[1] - a[1] * b[0], a[0] * b[0] + a[1] * b[1]) * 180 / Math.PI) > degrees;
  });
}

export function sidesOf(id, degrees) {
  const ring = drawnRing(id);
  const cuts = sharpTurns(ring, degrees);
  return cuts.map((from, k) => {
    const to = cuts[(k + 1) % cuts.length];
    const side = [ring[from]];
    for (let i = (from + 1) % ring.length; ; i = (i + 1) % ring.length) {
      side.push(ring[i]);
      if (i === to) return side;
    }
  });
}

export function resample(line, count) {
  const reached = [0];
  for (let i = 1; i < line.length; i++) reached.push(reached[i - 1] + len(sub(line[i], line[i - 1])));
  const total = reached[reached.length - 1];
  let j = 0;
  return Array.from({ length: count + 1 }, (_, k) => {
    const s = total * k / count;
    while (j < reached.length - 2 && reached[j + 1] < s) j++;
    const f = reached[j + 1] > reached[j] ? (s - reached[j]) / (reached[j + 1] - reached[j]) : 0;
    return blend(line[j], line[j + 1], clamp(f, 0, 1));
  });
}

export function relax(line, rounds = 14) {
  let points = resample(line, Math.round(pathLength(line) / 3));
  for (let r = 0; r < rounds * 2; r++) {
    const k = r % 2 ? -0.52 : 0.5;
    points = points.map((q, i) => {
      if (i === 0 || i === points.length - 1) return q;
      const a = points[i - 1];
      const b = points[i + 1];
      return [q[0] + k * ((a[0] + b[0]) / 2 - q[0]), q[1] + k * ((a[1] + b[1]) / 2 - q[1])];
    });
  }
  return points;
}

export function offsetLine(line, by) {
  return line.map((p, i) => {
    const t = sub(line[Math.min(line.length - 1, i + 1)], line[Math.max(0, i - 1)]);
    const l = len(t) || 1;
    return [p[0] - t[1] / l * by, p[1] + t[0] / l * by];
  });
}

export function extend(line, by) {
  const last = line.length - 1;
  const a = sub(line[0], line[1]);
  const b = sub(line[last], line[last - 1]);
  const la = len(a);
  const lb = len(b);
  return [
    [line[0][0] + a[0] / la * by, line[0][1] + a[1] / la * by],
    ...line,
    [line[last][0] + b[0] / lb * by, line[last][1] + b[1] / lb * by],
  ];
}

function crossing(a, b, c, d) {
  const r = sub(b, a);
  const s = sub(d, c);
  const q = r[0] * s[1] - r[1] * s[0];
  if (Math.abs(q) < 1e-9) return null;
  const ac = sub(c, a);
  const t = (ac[0] * s[1] - ac[1] * s[0]) / q;
  const u = (ac[0] * r[1] - ac[1] * r[0]) / q;
  return t >= 0 && t <= 1 && u >= 0 && u <= 1 ? [a[0] + r[0] * t, a[1] + r[1] * t] : null;
}

function corner(first, second) {
  const a = extend(first, REACH);
  const b = extend(second, REACH);
  let best = null;
  for (let i = a.length - 2; i >= 0; i--) {
    for (let j = 0; j < b.length - 1; j++) {
      const score = a.length - i + j;
      if (best && score >= best.score) break;
      const point = crossing(a[i], a[i + 1], b[j], b[j + 1]);
      if (point) best = { score, point };
    }
  }
  if (!best) throw new Error('Two sides of the drawing never meet');
  return best.point;
}

function cutAt(line, p, keep) {
  const far = line.map((q) => len(sub(q, p)));
  const nearest = far.indexOf(Math.min(...far));
  const clear = (q) => len(sub(q, p)) > 0.5;
  return keep === 'start'
    ? apartBy([...line.slice(0, nearest).filter(clear), p], 0.02)
    : apartBy([p, ...line.slice(nearest + 1).filter(clear)], 0.02);
}

export function offsetSides(sides, by) {
  const moved = sides.map((side) => offsetLine(side, by));
  const joined = [...moved];
  moved.forEach((side, i) => {
    const next = (i + 1) % moved.length;
    const point = corner(side, moved[next]);
    joined[i] = cutAt(joined[i], point, 'start');
    joined[next] = cutAt(joined[next], point, 'end');
  });
  return joined;
}

export function signedDistance(line, p) {
  let best = 1e18;
  let side = 1;
  for (let i = 0; i < line.length - 1; i++) {
    const a = line[i];
    const b = line[i + 1];
    const abx = b[0] - a[0];
    const aby = b[1] - a[1];
    const apx = p[0] - a[0];
    const apy = p[1] - a[1];
    const t = clamp((apx * abx + apy * aby) / (abx * abx + aby * aby), 0, 1);
    const dx = apx - abx * t;
    const dy = apy - aby * t;
    const d2 = dx * dx + dy * dy;
    if (d2 < best - 1e-9) {
      best = d2;
      side = abx * apy - aby * apx >= 0 ? 1 : -1;
    }
  }
  return Math.sqrt(best) * side;
}
