import { inflate } from './inflate.mjs';
import { onAxis, PAINT, PART } from './mesh.mjs';
import { HALF_STROKE, apartBy, area, blend, clamp, drawnLine, offsetLine, pathLength, relax, resample, smooth, sub } from './outline.mjs';

const HEAD = { neck: 25, face: 46, low: 17, high: 36, step: 11 * 0.8 };
const LEG = { hip: 22, foot: 33, low: 20, high: 30, step: 13 * 0.8, floor: 3 };

const flipped = ([x, y]) => [-x, y];

function onSpine([a, b], p) {
  const ab = sub(b, a);
  return blend(a, b, clamp(((p[0] - a[0]) * ab[0] + (p[1] - a[1]) * ab[1]) / (ab[0] ** 2 + ab[1] ** 2), 0, 1));
}

function roundness(body, { middle, thick, floor }) {
  const height = (x, y, side) => {
    const z = middle(x, y) + side * thick(x, y) * Math.sqrt(body.height(x, y));
    return floor === undefined ? z : Math.max(z, floor);
  };
  const slopeOf = (f, x, y) => [(f(x + 1, y) - f(x - 1, y)) / 2, (f(x, y + 1) - f(x, y - 1)) / 2];
  const normal = (x, y, side) => {
    const v = body.height(x, y);
    const r = Math.sqrt(v);
    const t = thick(x, y);
    if (side < 0 && floor !== undefined && middle(x, y) - t * r < floor) return [0, 0, -1];
    const [gx, gy] = body.slope(x, y);
    const [cx, cy] = slopeOf(middle, x, y);
    const [tx, ty] = slopeOf(thick, x, y);
    const bx = 0.5 * t * gx + v * tx;
    const by = 0.5 * t * gy + v * ty;
    return side > 0 ? [-(bx + r * cx), -(by + r * cy), r] : [-bx + r * cx, -by + r * cy, -r];
  };
  return { height, normal };
}

function addLimb(mesh, { line, root, close, part, half = false, spine, step, ...shape }) {
  const turn = area(half ? [...line, [0, line.at(-1)[1]]] : line) > 0 ? 1 : -1;
  const count = Math.round(pathLength(line) / step);
  const outer = resample(offsetLine(line, -HALF_STROKE * turn), count);
  const inner = resample(offsetLine(line, HALF_STROKE * turn), count);
  const body = inflate(apartBy(half ? [...outer, ...root, ...[...outer].reverse().map(flipped)] : [...outer, ...root], 0.02), 2);
  if (half) {
    outer[0][0] = 0;
    inner[0][0] = 0;
  }
  const from = [...outer, ...close];
  const to = [...inner, ...close];
  const core = to.map((p) => onSpine(spine, p));
  const { height, normal } = roundness(body, shape);
  const ring = (a, b, s, side, marks) => a.map((p, i) => {
    const q = blend(p, b[i], s);
    if (half && Math.abs(p[0]) < 1e-6) q[0] = 0;
    const n = normal(...q, side);
    return mesh.point([...q, height(...q, side)], half ? onAxis(q, n) : n, { part, ...marks });
  });

  const band = [0, 0.1, 0.3, 0.62, 1].map((s) => ring(from, to, s, 1));
  const skin = [0, 0.3, 0.62, 1].map((s) => ring(to, core, s, 1, { paint: PAINT.fill }));
  const under = [band[0], ...[0.12, 0.45, 1].map((s) => ring(from, core, s, -1, { paint: PAINT.under, hidden: s > 0.2 }))];
  [band, skin, under].forEach((rings) => mesh.strip(rings, !half));
}

function headLine() {
  const side = drawnLine('head-r').reverse();
  const join = side.findIndex(([x]) => x > 17);
  const [jx, jy] = side[join];
  const [kx, ky] = side[join + 2];
  const bend = (jy - ky) / (kx - jx) / (2 * jx);
  const crown = Array.from({ length: 7 }, (_, i) => {
    const x = jx * i / 7;
    return [x, jy + bend * (jx * jx - x * x)];
  });
  const right = [...crown, ...side.slice(join)];
  const line = relax([...right.slice(1).reverse().map(flipped), ...right]).filter(([x]) => x > -0.001);
  return line[0][0] > 0.01 ? [[0, line[0][1] + 0.002], ...line] : line;
}

export function addHead(mesh) {
  addLimb(mesh, {
    line: headLine(),
    root: [[60, 165], [38, 118]],
    close: [[52, 160], [0, 118]],
    part: PART.head,
    half: true,
    spine: [[0, 335], [0, 150]],
    step: HEAD.step,
    middle: (x, y) => HEAD.low + (HEAD.high - HEAD.low) * smooth(170, 340, y),
    thick: (x, y) => HEAD.neck + (HEAD.face - HEAD.neck) * smooth(180, 330, y),
  });
}

function legLine(id) {
  const line = relax(drawnLine(id));
  return area(line) < 0 ? line.reverse() : line;
}

export function addLegs(mesh) {
  const leg = ([hx, hy]) => {
    const reach = (x, y) => smooth(30, 150, Math.hypot(x - hx, y - hy));
    return {
      step: LEG.step,
      floor: LEG.floor,
      middle: (x, y) => LEG.low + (LEG.high - LEG.low) * reach(x, y),
      thick: (x, y) => LEG.hip + (LEG.foot - LEG.hip) * reach(x, y),
    };
  };
  addLimb(mesh, { ...leg([200, 95]), line: legLine('leg-tr'), root: [[170, 60]], close: [[178, 78]], part: PART.legTR, spine: [[318, 190], [205, 95]] });
  addLimb(mesh, { ...leg([155, -215]), line: legLine('leg-br'), root: [[120, -170]], close: [[128, -184]], part: PART.legBR, spine: [[238, -298], [160, -215]] });
}
