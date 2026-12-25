import { clamp } from './outline.mjs';

const UNIT = 438;
const HIGHEST_PLATE = 40;

const byte = (x, scale) => Math.round(clamp(x, -1, 1) * scale) & 255;

function shorts(values) {
  const n = values.length;
  const out = new Uint8Array(n * 2);
  values.forEach((v, i) => {
    const d = (v - (i ? values[i - 1] : 0)) & 65535;
    const z = ((d << 1) ^ (d & 32768 ? 65535 : 0)) & 65535;
    out[i] = z & 255;
    out[n + i] = z >> 8;
  });
  return out;
}

const bytes = (values) => Uint8Array.from(values, (v, i) => (v - (i ? values[i - 1] : 0)) & 255);

export function pack({ verts, tris }) {
  const place = [0, 1, 2].map((k) => shorts(Int16Array.from(verts, (v) => Math.round(clamp(v.p[k] / UNIT, -1, 1) * 32767))));
  const normal = [0, 1, 2].map((k) => bytes(Uint8Array.from(verts, (v) => byte(v.n[k], 127))));
  const kind = bytes(Uint8Array.from(verts, (v) => v.part + v.paint * 16));
  const up = bytes(Uint8Array.from(verts, (v) => byte(v.up / HIGHEST_PLATE, 255)));
  const light = bytes(Uint8Array.from(verts, (v) => byte(v.ao, 255)));
  const index = shorts(Uint16Array.from(tris.flat()));
  const data = Buffer.concat([...place, ...normal, kind, up, light, index]).toString('base64');
  return { verts: verts.length, indices: tris.length * 3, data };
}
