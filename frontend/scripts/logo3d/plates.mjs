import { onAxis, PAINT, PART } from './mesh.mjs';
import { HALF_STROKE, area, blend, extend, len, midX, offsetSides, pathLength, resample, sidesOf, signedDistance, sub } from './outline.mjs';

const BEVEL = { high: 14, over: 8 };
const CROWN = { high: 9, over: 48 };
const STEP = 17 * 0.8;
const DEPTHS = [0, 2.4, 6, 11, 18, 28];
const PLATES = [
  { id: 'cell-c', part: PART.c, half: true },
  { id: 'cell-n', part: PART.n, half: true },
  { id: 'cell-ne', part: PART.ne, half: false },
  { id: 'cell-se', part: PART.se, half: false },
  { id: 'cell-s', part: PART.s, half: true },
];

const touching = (a, b) => len(sub(a.at(-1), b[0])) < 0.6;
const turnsIn = (a, b) => {
  const u = sub(a.at(-1), a.at(-2));
  const v = sub(b[1], b[0]);
  return u[0] * v[1] - u[1] * v[0] < 0;
};

function walls(sides) {
  let joined = [];
  sides.forEach((side) => {
    const last = joined.at(-1);
    joined = last && touching(last, side) && turnsIn(last, side) ? [...joined.slice(0, -1), [...last, ...side.slice(1)]] : [...joined, side];
  });
  if (joined.length > 1 && touching(joined.at(-1), joined[0]) && turnsIn(joined.at(-1), joined[0])) {
    joined = [[...joined.at(-1), ...joined[0].slice(1)], ...joined.slice(1, -1)];
  }
  return joined.map((side) => {
    const last = side.length - 1;
    return extend(side.filter((_, i) => i % 3 === 0 || i <= 1 || i >= last - 1), 400);
  });
}

function splitAtAxis(line) {
  for (let i = 0; i < line.length - 1; i++) {
    const a = line[i];
    const b = line[i + 1];
    if ((a[0] < -1e-6 && b[0] > 1e-6) || (a[0] > 1e-6 && b[0] < -1e-6)) {
      const middle = [0, a[1] + (b[1] - a[1]) * (a[0] / (a[0] - b[0]))];
      return [[...line.slice(0, i + 1), middle], [middle, ...line.slice(i + 1)]];
    }
  }
  return null;
}

function rightHalf(pairs) {
  const split = pairs.flatMap(({ line, plate }) => {
    const lines = splitAtAxis(line);
    const plates = splitAtAxis(plate);
    return lines && plates ? lines.map((half, k) => ({ line: half, plate: plates[k] })) : [{ line, plate }];
  }).filter(({ line }) => midX(line) > 0);
  const start = split.findIndex(({ line }) => Math.abs(line[0][0]) < 0.6);
  const ordered = [...split.slice(start), ...split.slice(0, start)];
  Object.values(ordered[0]).forEach((side) => { side[0][0] = 0; });
  Object.values(ordered.at(-1)).forEach((side) => { side.at(-1)[0] = 0; });
  return ordered;
}

function plateOutline({ id, half }) {
  const lines = sidesOf(id, 30);
  const plates = offsetSides(lines, HALF_STROKE);
  const pairs = lines.map((line, i) => ({ line, plate: plates[i] }));
  const used = half ? rightHalf(pairs) : pairs;
  const along = (key) => used.flatMap((pair, k) => {
    const points = resample(pair[key], Math.max(2, Math.round(pathLength(pair.plate) / STEP)));
    return half && k === used.length - 1 ? points : points.slice(0, -1);
  });
  return { line: along('line'), edge: along('plate'), sides: walls(plates) };
}

function middleOf(ring) {
  const a = area(ring);
  let x = 0;
  let y = 0;
  ring.forEach((p, i) => {
    const q = ring[(i + 1) % ring.length];
    const w = p[0] * q[1] - q[0] * p[1];
    x += (p[0] + q[0]) * w;
    y += (p[1] + q[1]) * w;
  });
  return [x / (6 * a), y / (6 * a)];
}

function deepestOnAxis(edge, depth) {
  const top = edge[0][1];
  const bottom = edge.at(-1)[1];
  const spots = Array.from({ length: 59 }, (_, k) => [0, top + (bottom - top) * (k + 1) / 60]);
  return spots.reduce((best, p) => (depth(p) > depth(best) ? p : best));
}

function centreOf({ id, half }, edge, depth) {
  if (!half) return middleOf(edge);
  if (id === 'cell-n') return [0, edge.at(-1)[1] + (edge[0][1] - edge.at(-1)[1]) * 0.5];
  return deepestOnAxis(edge, depth);
}

function howFar(p, centre, depth, wanted) {
  let lo = 0;
  let hi = 1;
  for (let k = 0; k < 30; k++) {
    const m = (lo + hi) / 2;
    if (depth(blend(p, centre, m)) < wanted) lo = m;
    else hi = m;
  }
  return Math.min(hi, 0.8);
}

function addPlate(mesh, { height, normal }, plate) {
  const { line, edge, sides } = plateOutline(plate);
  const closed = !plate.half;
  const depth = (p) => Math.min(...sides.map((side) => signedDistance(side, p)));
  const raised = (x, y) => {
    let bevel = 1;
    let crown = 1;
    sides.forEach((side) => {
      const d = Math.max(0, signedDistance(side, [x, y]));
      bevel *= 1 - Math.exp(-d / BEVEL.over);
      crown *= 1 - Math.exp(-d / CROWN.over);
    });
    return BEVEL.high * bevel + CROWN.high * crown;
  };
  const e = 0.6;
  const tilt = (x, y) => {
    const n = normal(x, y, e);
    return [n[0] + (raised(x - e, y) - raised(x + e, y)) / (2 * e), n[1] + (raised(x, y - e) - raised(x, y + e)) / (2 * e), 1];
  };
  const groove = (p) => mesh.point([...p, height(...p)], onAxis(p, normal(...p)));
  const top = (q) => mesh.point([...q, height(...q) + raised(...q)], onAxis(q, tilt(...q)), { part: plate.part, paint: PAINT.fill, up: raised(...q) });

  mesh.strip([line.map(groove), edge.map(groove)], closed);
  const centre = centreOf(plate, edge, depth);
  const levels = DEPTHS.filter((d) => d < depth(centre) * 0.72);
  const foot = edge.map((p) => mesh.point([...p, height(...p)], onAxis(p, tilt(...blend(p, centre, 0.012))), { part: plate.part, paint: PAINT.fill }));
  const steps = levels.slice(1).map((d) => edge.map((p) => blend(p, centre, howFar(p, centre, depth, d))));
  const inner = [0.36, 0.7].map((s) => steps.at(-1).map((q) => blend(q, centre, s)));
  const rings = [foot, ...[...steps, ...inner].map((ring) => ring.map(top))];
  mesh.strip(rings, closed);
  mesh.fan(rings.at(-1), top(centre), closed);
}

export function addPlates(mesh, surface) {
  PLATES.forEach((plate) => addPlate(mesh, surface, plate));
}
