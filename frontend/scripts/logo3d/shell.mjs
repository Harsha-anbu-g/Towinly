import { inflate } from './inflate.mjs';
import { onAxis, PAINT } from './mesh.mjs';
import { HALF_STROKE, blend, clamp, len, midX, offsetSides, resample, sidesOf, signedDistance, sub } from './outline.mjs';

const BASE = 46;
const LIP = 20;
const DOME = { height: 136, power: 0.74 };
const RIM_WIDTH = HALF_STROKE * 1.5;
const STEPS = 60;
const BACK = { middle: [0, 46], drop: 7 };
const BELLY = [0, 20];
const ALWAYS_LIT = 0.85;
const UNDER_RIM = [[-1, 3], [-1.5, 6], [-3, 6], [-8, BACK.drop]];
const RIM = [0, 0.3, 0.58, 0.8, 0.94];
const BELLY_RINGS = [[0.975, -9, 0.75], [0.9, -20, 1.4], [0.6, -25, 6]];

function outwardFrom(edge) {
  const n = edge.length - 1;
  const facing = edge.map((_, i) => {
    const t = sub(edge[(i + 1) % n], edge[(i - 1 + n) % n]);
    const l = len(t);
    return [t[1] / l, -t[0] / l];
  });
  return (p) => {
    let best = 1e18;
    let out = [0, 0];
    for (let i = 0; i < n; i++) {
      const a = edge[i];
      const ab = sub(edge[i + 1], a);
      const t = clamp(((p[0] - a[0]) * ab[0] + (p[1] - a[1]) * ab[1]) / (ab[0] ** 2 + ab[1] ** 2), 0, 1);
      const d = len(sub(p, [a[0] + ab[0] * t, a[1] + ab[1] * t]));
      if (d >= best) continue;
      best = d;
      const f = blend(facing[i], facing[i + 1], t);
      const l = len(f) || 1;
      out = [f[0] / l, f[1] / l];
    }
    return out;
  };
}

export function shellSurface() {
  const sides = sidesOf('shell', 14);
  const outer = offsetSides(sides, -HALF_STROKE);
  const dome = inflate(offsetSides(sides, HALF_STROKE).flatMap((side) => side.slice(0, -1)), 3);
  const fine = outer.map((side) => resample(side, 200).slice(0, -1));
  const edge = [...fine.flat(), fine[0][0]];
  const outward = outwardFrom(edge);
  const swell = (x, y) => DOME.height * dome.height(x, y) ** DOME.power;
  const inward = (x, y) => signedDistance(edge, [x, y]) / RIM_WIDTH;
  const height = (x, y) => BASE + LIP * Math.sqrt(1 - (1 - clamp(inward(x, y), 0, 1)) ** 2) + swell(x, y);
  const normal = (x, y, e = 0.5) => {
    const gx = (swell(x - e, y) - swell(x + e, y)) / (2 * e);
    const gy = (swell(x, y - e) - swell(x, y + e)) / (2 * e);
    const t = clamp(inward(x, y), 0.02, 1);
    const slope = LIP * (1 - t) / Math.sqrt(1 - (1 - t) ** 2) / RIM_WIDTH;
    const [ox, oy] = slope > 0 ? outward([x, y]) : [0, 0];
    return [gx + ox * slope, gy + oy * slope, 1];
  };
  return { sides, outer, outward, height, normal };
}

export function addShell(mesh, { sides, outer, outward, height, normal }) {
  const right = midX(sides[0]) > 0 ? 0 : 1;
  const line = resample(sides[right], STEPS);
  const edge = resample(outer[right], STEPS);
  line[0][0] = edge[0][0] = line[STEPS][0] = edge[STEPS][0] = 0;

  const ring = (place, make) => line.map((p, i) => {
    const q = place(p, i);
    if (Math.abs(p[0]) < 1e-6) q[0] = 0;
    return make(q, i);
  });
  const surface = (drop, marks) => (q) => mesh.point([...q, height(...q) - drop], onAxis(q, normal(...q)), marks);
  const lit = { ao: ALWAYS_LIT };

  const under = UNDER_RIM.map(([s, drop]) => ring((p, i) => blend(p, edge[i], s), surface(drop, lit)));
  [0.45, 0.8].forEach((s) => under.push(ring((p, i) => blend(blend(p, edge[i], -8), BACK.middle, s), surface(BACK.drop, lit))));
  const rim = RIM.map((s) => ring((p, i) => blend(p, edge[i], s), surface(0)));
  rim.push(ring((p, i) => blend(p, edge[i], 1), (q, i) => {
    const tip = i === 0 || i === STEPS;
    const n = tip ? [0, (i === 0) === (line[0][1] > line[STEPS][1]) ? 1 : -1, 0] : [...outward(q), 0];
    return mesh.point([...q, BASE], onAxis(q, n));
  }));
  mesh.strip([rim[0], ...under]);
  mesh.fan(under.at(-1), mesh.point([...BACK.middle, height(...BACK.middle) - BACK.drop], [0, 0, 1], lit));
  mesh.strip(rim);

  const outline = rim.at(-1);
  const belly = [outline, ...BELLY_RINGS.map(([s, dz, nz]) => edge.map((p, i) => {
    const q = blend(BELLY, p, s);
    const [nx, ny] = mesh.verts[outline[i]].n;
    return mesh.point([Math.abs(p[0]) < 1e-6 ? 0 : q[0], q[1], BASE + dz], [nx, ny, -nz], { paint: PAINT.under, hidden: s < 0.95 });
  }))];
  mesh.strip(belly);
  mesh.fan(belly.at(-1), mesh.point([...BELLY, BASE - 26], [0, 0, -1], { paint: PAINT.under, hidden: true }));
}
