import { DATA, INDICES, VERTS } from './model.js';

const STRIDE = 12;
const MIRROR = [0, 1, 2, 7, 6, 5, 4, 3, 8, 11, 12, 9, 10];

const VERTEX = `
attribute vec3 aPos;
attribute vec2 aKind;
attribute vec3 aNor;
attribute float aAo;
uniform vec2 uView;
uniform vec4 uTurn;
uniform vec4 uHead;
uniform vec2 uTuck;
uniform float uRise[13];
varying vec3 vNormal;
varying vec3 vPoint;
varying vec4 vInfo;
const float CAMERA = 7.0;
const float UP = 0.091324;
mat3 turn(vec4 a) {
  return mat3(a.y, 0.0, -a.x, 0.0, 1.0, 0.0, a.x, 0.0, a.y) * mat3(1.0, 0.0, 0.0, 0.0, a.w, a.z, 0.0, -a.z, a.w);
}
void main() {
  float paint = floor(aKind.x / 16.0);
  float part = aKind.x - paint * 16.0;
  float own = 0.0;
  for (int i = 0; i < 13; i++) { if (abs(float(i) - part) < 0.5) own = uRise[i]; }
  float up = aKind.y / 255.0 * UP;
  bool plate = part > 0.5 && part < 7.5;
  bool head = part > 7.5 && part < 8.5;
  bool leg = part > 8.5;
  float grown = plate ? uRise[0] : own;
  vec3 p = aPos;
  p.z = plate ? (p.z - up) * grown + up * own : p.z * grown;
  vec3 n = normalize(vec3(aNor.xy * max(grown, 0.02), aNor.z));
  if (head) {
    vec3 pivot = vec3(0.0, 0.38, 0.045 * grown);
    mat3 look = turn(mix(vec4(0.0, 1.0, 0.0, 1.0), uHead, smoothstep(0.34, 0.68, aPos.y)));
    p = look * (p - pivot) + pivot;
    n = look * n;
    vec3 inside = vec3(0.0, 0.16, 0.18) + (p - vec3(0.0, 0.6, 0.08)) * 0.4;
    inside.z *= uRise[0];
    p = mix(p, inside, uTuck.x);
  }
  if (leg) {
    float side = part < 10.5 ? 1.0 : -1.0;
    vec2 hip = part < 9.5 || (part > 10.5 && part < 11.5) ? vec2(0.40 * side, 0.235) : vec2(0.33 * side, -0.47);
    vec3 inside = vec3(hip * 0.55, 0.17) + (p - vec3(hip, 0.06)) * 0.45;
    inside.z *= uRise[0];
    p = mix(p, inside, uTuck.y);
  }
  mat3 m = turn(uTurn);
  vec3 middle = vec3(0.0, 0.0, 0.16 * uRise[0]);
  p = m * (p - middle) + middle;
  vNormal = m * n;
  vPoint = p;
  vInfo = vec4(paint, mix(1.0, aAo, clamp(own, 0.0, 1.0)), own, head || leg ? 1.0 : 0.0);
  float layer = plate ? 1.0 : head || leg ? (paint < 0.5 ? -1.0 : -2.0) : 0.0;
  float w = CAMERA - p.z;
  float near = CAMERA - 1.7;
  float far = CAMERA + 1.7;
  float depth = ((far + near) * w - 2.0 * far * near) / (far - near);
  gl_Position = vec4(p.xy * uView * CAMERA, depth - layer * 0.0012 * w * (1.0 - clamp(uRise[0], 0.0, 1.0)), w);
}`;

const FRAGMENT = `
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec3 vNormal;
varying vec3 vPoint;
varying vec4 vInfo;
uniform vec3 uLine;
uniform vec3 uFill;
uniform vec3 uFlatShell;
uniform vec3 uFlatLimb;
const float CAMERA = 7.0;
const vec3 GROUND = vec3(0.93, 0.88, 0.79);
const vec3 KEY = vec3(1.0, 0.96, 0.88);
const vec3 LAMP = vec3(-0.465594, 0.670456, 0.577337);
const vec3 RIM = vec3(0.891552, 0.124403, 0.435410);
vec3 toGamma(vec3 c) { return max(1.055 * pow(max(c, vec3(0.0)), vec3(0.416667)) - 0.055, vec3(0.0)); }
float softbox(vec3 r, vec3 d, vec2 size, float blur) {
  float z = dot(r, d);
  if (z <= 0.02) return 0.0;
  vec3 s = normalize(cross(vec3(0.0, 1.0, 0.0), d));
  vec2 e = abs(vec2(dot(r, s), dot(r, cross(d, s))) / z) - size + 0.12;
  return 1.0 - smoothstep(-blur, blur, length(max(e, 0.0)) - 0.12 + min(max(e.x, e.y), 0.0));
}
void main() {
  bool fill = vInfo.x < 0.5;
  float under = clamp(vInfo.x - 1.0, 0.0, 1.0);
  float ao = mix(0.28, 1.0, vInfo.y);
  float own = clamp(vInfo.z, 0.0, 1.0);
  vec3 albedo = fill ? uFill : uLine * mix(1.0, 0.45, under);
  vec3 n = normalize(vNormal);
  vec3 v = normalize(vec3(0.0, 0.0, CAMERA) - vPoint);
  float nv = clamp(dot(n, v), 0.0, 1.0);
  float lambert = clamp((dot(n, LAMP) + 0.45) / 1.45, 0.0, 1.0);
  vec3 bounce = max(vec3(ao), ((ao * (2.0404 * albedo - 0.3324) + (-4.7951 * albedo + 0.6417)) * ao + (2.7552 * albedo + 0.6903)) * ao);
  vec3 ambient = mix(GROUND, vec3(1.0), smoothstep(-0.9, 0.9, n.y * 0.75 + n.z * 0.25));
  vec3 color = albedo * bounce * (ambient * 0.66 + KEY * lambert * lambert * mix(0.35, 1.0, smoothstep(0.15, 0.75, ao)));
  vec3 r = reflect(-v, n);
  float fresnel = 0.04 + 0.53 * pow(1.0 - nv, 5.0);
  float open = clamp(pow(nv + ao, 2.0) - 1.0 + ao, 0.0, 1.0);
  vec3 room = mix(GROUND * 0.55, vec3(0.9), smoothstep(-0.6, 0.9, r.y));
  room += softbox(r, LAMP, vec2(0.42, 0.5), 0.42) * 9.0 + softbox(r, RIM, vec2(0.12, 0.9), 0.42) * 3.2;
  color += room * fresnel * open * (fill ? 0.4 : 0.12 * (1.0 - under));
  float top = max(max(color.r, color.g), max(color.b, 0.0001));
  color *= (top < 0.72 ? top : 1.0 - 0.28 * exp(-(top - 0.72) / 0.28)) / top;
  vec3 paper = fill ? toGamma(albedo) : vInfo.w > 0.5 ? uFlatLimb : uFlatShell;
  color = mix(paper, toGamma(color), smoothstep(0.0, 0.6, own));
  color += (fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453) - 0.5) * 0.004;
  float alpha = fill ? smoothstep(0.0, 0.34, own) : 1.0;
  gl_FragColor = vec4(clamp(color, 0.0, 1.0) * alpha, alpha);
}`;

function decode() {
  const raw = Uint8Array.from(atob(DATA), (c) => c.charCodeAt(0));
  let at = 0;
  const bytes = (n) => {
    const out = raw.slice(at, at + n);
    for (let i = 1; i < n; i++) out[i] += out[i - 1];
    at += n;
    return out;
  };
  const shorts = (n) => {
    const out = new Int16Array(n);
    for (let i = 0, last = 0; i < n; i++) {
      const z = raw[at + i] | (raw[at + n + i] << 8);
      last += (z >> 1) ^ -(z & 1);
      out[i] = last;
    }
    at += n * 2;
    return out;
  };
  const place = [shorts(VERTS), shorts(VERTS), shorts(VERTS)];
  const [nx, ny, nz, kind, up, ao] = Array.from({ length: 6 }, () => bytes(VERTS));
  const half = shorts(INDICES);
  const view = new DataView(new ArrayBuffer(VERTS * 2 * STRIDE));
  for (let i = 0; i < VERTS * 2; i++) {
    const k = i % VERTS;
    const side = i < VERTS ? 1 : -1;
    const o = i * STRIDE;
    view.setInt16(o, place[0][k] * side, true);
    view.setInt16(o + 2, place[1][k], true);
    view.setInt16(o + 4, place[2][k], true);
    view.setUint8(o + 6, side > 0 ? kind[k] : (kind[k] & 240) + MIRROR[kind[k] & 15]);
    view.setUint8(o + 7, up[k]);
    view.setInt8(o + 8, ((nx[k] << 24) >> 24) * side);
    view.setUint8(o + 9, ny[k]);
    view.setUint8(o + 10, nz[k]);
    view.setUint8(o + 11, ao[k]);
  }
  const index = new Uint16Array(INDICES * 2);
  for (let i = 0; i < INDICES; i += 3) {
    index.set([half[i], half[i + 1], half[i + 2]], i);
    index.set([half[i] + VERTS, half[i + 2] + VERTS, half[i + 1] + VERTS], INDICES + i);
  }
  return { vertices: view.buffer, index };
}

const channels = (hex) => [1, 3, 5].map((i) => parseInt(hex.trim().slice(i, i + 2), 16) / 255);
const linear = (hex) => channels(hex).map((c) => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4));

function link(gl) {
  const made = gl.createProgram();
  [[gl.VERTEX_SHADER, VERTEX], [gl.FRAGMENT_SHADER, FRAGMENT]].forEach(([type, source]) => {
    const shader = gl.createShader(type);
    gl.shaderSource(shader, source);
    gl.compileShader(shader);
    gl.attachShader(made, shader);
  });
  gl.linkProgram(made);
  if (!gl.getProgramParameter(made, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(made) || 'The logo shader did not link');
  return made;
}

export function createRenderer(gl, { line, fill, flatShell = line, flatLimb = line }) {
  const { vertices, index } = decode();
  const made = link(gl);
  const at = (name) => gl.getUniformLocation(made, name);
  const view = at('uView');
  const turn = at('uTurn');
  const head = at('uHead');
  const tuck = at('uTuck');
  const rise = at('uRise');
  const attribute = (name, size, type, unit, offset) => {
    const place = gl.getAttribLocation(made, name);
    gl.enableVertexAttribArray(place);
    gl.vertexAttribPointer(place, size, type, unit, STRIDE, offset);
  };

  gl.useProgram(made);
  gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
  gl.bufferData(gl.ARRAY_BUFFER, vertices, gl.STATIC_DRAW);
  gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, gl.createBuffer());
  gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, index, gl.STATIC_DRAW);
  attribute('aPos', 3, gl.SHORT, true, 0);
  attribute('aKind', 2, gl.UNSIGNED_BYTE, false, 6);
  attribute('aNor', 3, gl.BYTE, true, 8);
  attribute('aAo', 1, gl.UNSIGNED_BYTE, true, 11);
  gl.uniform3fv(at('uLine'), linear(line));
  gl.uniform3fv(at('uFill'), linear(fill));
  gl.uniform3fv(at('uFlatShell'), channels(flatShell));
  gl.uniform3fv(at('uFlatLimb'), channels(flatLimb));
  gl.enable(gl.DEPTH_TEST);
  gl.enable(gl.CULL_FACE);
  gl.clearColor(0, 0, 0, 0);

  return function draw(frame, { width, height, scale }) {
    gl.viewport(0, 0, width, height);
    gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
    gl.uniform2f(view, scale, scale * width / height);
    gl.uniform4f(turn, Math.sin(frame.yaw), Math.cos(frame.yaw), Math.sin(frame.pitch), Math.cos(frame.pitch));
    gl.uniform4f(head, Math.sin(frame.headYaw), Math.cos(frame.headYaw), Math.sin(frame.headPitch), Math.cos(frame.headPitch));
    gl.uniform2f(tuck, frame.tuckHead, frame.tuckLegs);
    gl.uniform1fv(rise, frame.rise);
    gl.drawElements(gl.TRIANGLES, index.length, gl.UNSIGNED_SHORT, 0);
  };
}
