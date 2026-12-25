export const PART = { shell: 0, c: 1, n: 2, ne: 3, se: 4, s: 5, sw: 6, nw: 7, head: 8, legTR: 9, legBR: 10, legTL: 11, legBL: 12 };
export const PAINT = { fill: 0, line: 1, under: 2 };

const OTHER_SIDE = { [PART.ne]: PART.nw, [PART.se]: PART.sw, [PART.legTR]: PART.legTL, [PART.legBR]: PART.legBL };

const apart = (a, b) => Math.hypot(a[0] - b[0], a[1] - b[1], a[2] - b[2]);
const minus = (a, b) => [a[0] - b[0], a[1] - b[1], a[2] - b[2]];

function unit(v) {
  const l = Math.hypot(...v) || 1;
  return [v[0] / l, v[1] / l, v[2] / l];
}

export const onAxis = (p, n) => (Math.abs(p[0]) < 1e-6 ? [0, n[1], n[2]] : n);

export function createMesh() {
  const verts = [];
  const tris = [];

  const point = (p, n, { part = PART.shell, paint = PAINT.line, up = 0, ...marks } = {}) => verts.push({ p, n: unit(n), part, paint, up, ...marks }) - 1;

  const triangle = (corners) => {
    const [i, j, k] = corners;
    if (i === j || j === k || i === k) return;
    const u = minus(verts[j].p, verts[i].p);
    const v = minus(verts[k].p, verts[i].p);
    const face = [u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]];
    if (Math.hypot(...face) < 1e-3) return;
    const agrees = [0, 1, 2].reduce((sum, a) => sum + face[a] * (verts[i].n[a] + verts[j].n[a] + verts[k].n[a]), 0);
    tris.push(agrees < 0 ? [i, k, j] : corners);
  };

  const strip = (rings, closed) => {
    for (let r = 0; r < rings.length - 1; r++) {
      const a = rings[r];
      const b = rings[r + 1];
      for (let i = 0; i < (closed ? a.length : a.length - 1); i++) {
        const j = (i + 1) % a.length;
        const straight = apart(verts[a[i]].p, verts[b[j]].p) <= apart(verts[a[j]].p, verts[b[i]].p);
        const pair = straight ? [[a[i], a[j], b[j]], [a[i], b[j], b[i]]] : [[a[i], a[j], b[i]], [a[j], b[j], b[i]]];
        pair.forEach(triangle);
      }
    }
  };

  const fan = (ring, middle, closed) => {
    for (let i = 0; i < (closed ? ring.length : ring.length - 1); i++) triangle([ring[i], ring[(i + 1) % ring.length], middle]);
  };

  return { verts, tris, point, strip, fan };
}

export function mirrored({ verts, tris }) {
  const n = verts.length;
  const flip = ([x, y, z]) => [-x, y, z];
  return {
    verts: [...verts, ...verts.map((v) => ({ ...v, p: flip(v.p), n: flip(v.n), part: OTHER_SIDE[v.part] ?? v.part }))],
    tris: [...tris, ...tris.map(([a, b, c]) => [a + n, c + n, b + n])],
  };
}

export function visible({ verts, tris }) {
  const order = new Map();
  const renumber = (i) => {
    if (!order.has(i)) order.set(i, order.size);
    return order.get(i);
  };
  const kept = tris.filter((t) => !t.some((i) => verts[i].hidden)).map((t) => t.map(renumber));
  return { verts: [...order.keys()].map((i) => verts[i]), tris: kept };
}
