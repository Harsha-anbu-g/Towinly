const RAYS = 220;
const FAR = 420;
const GROUND = { reach: 500, light: 0.62 };
const GOLDEN = 2.399963229728653;

function boxTree({ verts, tris }) {
  const corners = Float64Array.from(tris.flatMap((t) => t.flatMap((i) => verts[i].p)));
  const middle = (t, axis) => (corners[t * 9 + axis] + corners[t * 9 + 3 + axis] + corners[t * 9 + 6 + axis]) / 3;
  const grow = (members) => {
    const min = [1e9, 1e9, 1e9];
    const max = [-1e9, -1e9, -1e9];
    members.forEach((t) => {
      for (let k = 0; k < 9; k++) {
        const v = corners[t * 9 + k];
        if (v < min[k % 3]) min[k % 3] = v;
        if (v > max[k % 3]) max[k % 3] = v;
      }
    });
    if (members.length <= 6) return { min, max, members };
    const [axis] = [0, 1, 2].sort((a, b) => (max[b] - min[b]) - (max[a] - min[a]));
    const sorted = [...members].sort((a, b) => middle(a, axis) - middle(b, axis));
    const cut = sorted.length >> 1;
    return { min, max, left: grow(sorted.slice(0, cut)), right: grow(sorted.slice(cut)) };
  };
  return { corners, root: grow(tris.map((_, i) => i)) };
}

function meetsBox({ min, max }, from, inverse) {
  let near = 0;
  let far = FAR;
  for (let a = 0; a < 3; a++) {
    const one = (min[a] - from[a]) * inverse[a];
    const two = (max[a] - from[a]) * inverse[a];
    near = Math.max(near, Math.min(one, two));
    far = Math.min(far, Math.max(one, two));
  }
  return near <= far;
}

function meetsTriangle(c, b, o, d) {
  const e1x = c[b + 3] - c[b];
  const e1y = c[b + 4] - c[b + 1];
  const e1z = c[b + 5] - c[b + 2];
  const e2x = c[b + 6] - c[b];
  const e2y = c[b + 7] - c[b + 1];
  const e2z = c[b + 8] - c[b + 2];
  const px = d[1] * e2z - d[2] * e2y;
  const py = d[2] * e2x - d[0] * e2z;
  const pz = d[0] * e2y - d[1] * e2x;
  const det = e1x * px + e1y * py + e1z * pz;
  if (Math.abs(det) < 1e-9) return false;
  const inv = 1 / det;
  const tx = o[0] - c[b];
  const ty = o[1] - c[b + 1];
  const tz = o[2] - c[b + 2];
  const u = (tx * px + ty * py + tz * pz) * inv;
  if (u < 0 || u > 1) return false;
  const qx = ty * e1z - tz * e1y;
  const qy = tz * e1x - tx * e1z;
  const qz = tx * e1y - ty * e1x;
  const v = (d[0] * qx + d[1] * qy + d[2] * qz) * inv;
  if (v < 0 || u + v > 1) return false;
  const t = (e2x * qx + e2y * qy + e2z * qz) * inv;
  return t > 0.05 && t < FAR;
}

function blocked({ corners, root }, from, ray) {
  const inverse = ray.map((a) => 1 / a);
  const waiting = [root];
  while (waiting.length) {
    const box = waiting.pop();
    if (!meetsBox(box, from, inverse)) continue;
    if (!box.members) waiting.push(box.left, box.right);
    else if (box.members.some((t) => meetsTriangle(corners, t * 9, from, ray))) return true;
  }
  return false;
}

const RAY_FAN = Array.from({ length: RAYS }, (_, i) => {
  const r = Math.sqrt((i + 0.5) / RAYS);
  const turn = i * GOLDEN;
  return [r * Math.cos(turn), r * Math.sin(turn), Math.sqrt(1 - r * r)];
});

function openness(tree, { p, n }) {
  const s = n[2] < -0.999 ? [0, -1, 0] : [1 - n[0] * n[0] / (1 + n[2]), -n[0] * n[1] / (1 + n[2]), -n[0]];
  const t = [n[1] * s[2] - n[2] * s[1], n[2] * s[0] - n[0] * s[2], n[0] * s[1] - n[1] * s[0]];
  const from = p.map((v, k) => v + n[k] * 0.8);
  const light = RAY_FAN.reduce((sum, d) => {
    const ray = [0, 1, 2].map((k) => s[k] * d[0] + t[k] * d[1] + n[k] * d[2]);
    if (blocked(tree, from, ray)) return sum;
    const down = ray[2] < 0 && -from[2] / ray[2] < GROUND.reach;
    return sum + (down ? GROUND.light : 1);
  }, 0);
  return light / RAYS;
}

export function bakeLight(whole, verts) {
  const tree = boxTree(whole);
  verts.forEach((v) => { v.ao ??= openness(tree, v); });
}
