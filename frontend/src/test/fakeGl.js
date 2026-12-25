import { vi } from 'vitest';

export function fakeGl({ links = true } = {}) {
  const uploads = [];
  const uniforms = {};
  const known = {
    bufferData: (_target, data) => uploads.push(data),
    getProgramParameter: () => links,
    getProgramInfoLog: () => 'no link',
    getUniformLocation: (_program, name) => name,
    uniform3fv: (name, value) => { uniforms[name] = value; },
    getExtension: () => ({ loseContext() {} }),
    drawElements: vi.fn(),
  };
  const gl = new Proxy(known, {
    get: (target, key) => target[key] ?? (/^[A-Z_]+$/.test(String(key)) ? String(key) : () => ({})),
  });
  return { gl, uploads, uniforms, drawn: known.drawElements };
}
