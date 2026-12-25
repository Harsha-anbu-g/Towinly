import { clamp } from './outline.mjs';

const EDGE = 1e-6;
const OVER_RELAX = 1.93;
const MOST_ROUNDS = 2600;
const SPILL = 14;

function insideDistance(ring, px, py) {
  let best = 1e18;
  let inside = false;
  for (let k = 0, m = ring.length - 1; k < ring.length; m = k++) {
    const [ax, ay] = ring[m];
    const [bx, by] = ring[k];
    const abx = bx - ax;
    const aby = by - ay;
    const apx = px - ax;
    const apy = py - ay;
    const l = abx * abx + aby * aby;
    const t = l ? clamp((apx * abx + apy * aby) / l, 0, 1) : 0;
    const dx = apx - abx * t;
    const dy = apy - aby * t;
    const d2 = dx * dx + dy * dy;
    if (d2 < best) best = d2;
    if ((ay > py) !== (by > py) && px < (bx - ax) * (py - ay) / (by - ay) + ax) inside = !inside;
  }
  return Math.sqrt(best) * (inside ? 1 : -1);
}

function gridOver(ring, cell) {
  const xs = ring.map((p) => p[0]);
  const ys = ring.map((p) => p[1]);
  const x0 = Math.min(...xs) - 4 * cell;
  const y0 = Math.min(...ys) - 4 * cell;
  const wide = Math.ceil((Math.max(...xs) - x0) / cell) + 5;
  const high = Math.ceil((Math.max(...ys) - y0) / cell) + 5;
  const depth = Float64Array.from({ length: wide * high }, (_, c) => insideDistance(ring, x0 + (c % wide) * cell, y0 + Math.floor(c / wide) * cell));
  return { x0, y0, wide, high, depth, cell };
}

function membrane({ wide, high, depth }) {
  const nodes = [];
  for (let j = 1; j < high - 1; j++) {
    for (let i = 1; i < wide - 1; i++) {
      const c = j * wide + i;
      if (depth[c] <= EDGE) continue;
      const arm = (q) => (depth[q] > EDGE ? 1 : clamp(depth[c] / (depth[c] - depth[q]), 0.02, 1));
      const e = arm(c + 1);
      const w = arm(c - 1);
      const n = arm(c + wide);
      const s = arm(c - wide);
      nodes.push([
        c,
        depth[c + 1] > EDGE ? 2 / (e * (e + w)) : 0,
        depth[c - 1] > EDGE ? 2 / (w * (e + w)) : 0,
        depth[c + wide] > EDGE ? 2 / (n * (n + s)) : 0,
        depth[c - wide] > EDGE ? 2 / (s * (n + s)) : 0,
        1 / (2 / (e * w) + 2 / (n * s)),
      ]);
    }
  }
  return nodes;
}

function blowUp({ wide, high }, nodes) {
  const u = new Float64Array(wide * high);
  for (let round = 0; round < MOST_ROUNDS; round++) {
    let moved = 0;
    for (const [c, e, w, n, s, share] of nodes) {
      const step = (1 + e * u[c + 1] + w * u[c - 1] + n * u[c + wide] + s * u[c - wide]) * share - u[c];
      u[c] += OVER_RELAX * step;
      if (Math.abs(step) > moved) moved = Math.abs(step);
    }
    if (moved < 1e-7) break;
  }
  const top = u.reduce((max, v) => (v > max ? v : max), 0);
  return u.map((v) => v / top);
}

function spill(u, { wide, high }, nodes) {
  const known = new Uint8Array(wide * high);
  nodes.forEach(([c]) => { known[c] = 1; });
  const around = [1, -1, wide, -wide, wide + 1, wide - 1, -wide + 1, -wide - 1];
  for (let pass = 0; pass < SPILL; pass++) {
    const found = [];
    for (let j = 2; j < high - 2; j++) {
      for (let i = 2; i < wide - 2; i++) {
        const c = j * wide + i;
        if (known[c]) continue;
        const guesses = around.filter((o) => known[c + o] && known[c + 2 * o]).map((o) => 2 * u[c + o] - u[c + 2 * o]);
        if (guesses.length) found.push([c, Math.min(-1e-4, guesses.reduce((a, b) => a + b, 0) / guesses.length)]);
      }
    }
    found.forEach(([c, v]) => { u[c] = v; known[c] = 1; });
  }
}

const cubic = (a, b, c, d, t) => b + 0.5 * t * (c - a + t * (2 * a - 5 * b + 4 * c - d + t * (3 * (b - c) + d - a)));

export function inflate(ring, cell) {
  const grid = gridOver(ring, cell);
  const nodes = membrane(grid);
  const u = blowUp(grid, nodes);
  spill(u, grid, nodes);
  const { x0, y0, wide, high } = grid;
  const raw = (x, y) => {
    const fx = clamp((x - x0) / cell, 1, wide - 3.001);
    const fy = clamp((y - y0) / cell, 1, high - 3.001);
    const i = Math.floor(fx);
    const j = Math.floor(fy);
    const row = (k) => {
      const b = k * wide + i;
      return cubic(u[b - 1], u[b], u[b + 1], u[b + 2], fx - i);
    };
    return cubic(row(j - 1), row(j), row(j + 1), row(j + 2), fy - j);
  };
  const e = cell * 0.5;
  return {
    height: (x, y) => Math.max(0, raw(x, y)),
    slope: (x, y) => [(raw(x + e, y) - raw(x - e, y)) / (2 * e), (raw(x, y + e) - raw(x, y - e)) / (2 * e)],
  };
}
