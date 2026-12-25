import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { fakeGl } from '../../test/fakeGl';
import { mountStage } from './stage';

let frames;
let watcher;
let host;
let gl;
let drawn;
let hidden;
let stop;

const runFrames = (count, from = 1000) => {
  for (let i = 0; i < count && frames.length; i++) frames.shift()(from + i * (1000 / 60));
};
const onScreen = (ratio) => watcher.report([{ isIntersecting: ratio > 0, intersectionRatio: ratio }]);
const pretend = (context) => vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(context);
const mount = (options) => { stop = mountStage(host, options); return stop; };

beforeEach(() => {
  frames = [];
  hidden = false;
  stop = null;
  vi.stubGlobal('requestAnimationFrame', (run) => frames.push(run));
  vi.stubGlobal('cancelAnimationFrame', () => { frames = []; });
  vi.stubGlobal('matchMedia', () => ({ matches: true }));
  vi.stubGlobal('IntersectionObserver', class {
    constructor(report) { this.report = report; watcher = this; }
    observe() {}
    disconnect() { this.gone = true; }
  });
  vi.spyOn(document, 'hidden', 'get').mockImplementation(() => hidden);
  host = document.createElement('span');
  host.style.setProperty('--logo-green', '#025E32');
  host.style.setProperty('--logo3d-fill', '#fbf8f0');
  Object.defineProperty(host, 'clientWidth', { value: 150, configurable: true });
  document.body.append(host);
  ({ gl, drawn } = fakeGl());
});
afterEach(() => {
  stop?.();
  host.remove();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

const expectFlat = () => {
  expect(host.className).toBe('');
  expect(host.querySelector('canvas')).toBeNull();
};

describe('3D logo stage', () => {
  it.each([
    ['the browser has no 3D', () => null],
    ['the graphics chip refuses the shader', () => fakeGl({ links: false }).gl],
  ])('leaves the drawn logo alone when %s', (_why, context) => {
    pretend(context());
    expect(mount({ act: 'lift' })).toBeNull();
    expectFlat();
  });

  it('covers the drawn logo, then waits to be seen whole before it moves', () => {
    pretend(gl);
    mount({ act: 'lift' });
    expect(host.className).toBe('is-solid');
    onScreen(0.5);
    expect(frames).toHaveLength(0);
    onScreen(1);
    expect(host.classList.contains('is-playing')).toBe(true);
    expect(frames).toHaveLength(1);
  });

  it('draws nothing at all once it is at rest', () => {
    pretend(gl);
    mount({ act: 'lift' });
    onScreen(1);
    runFrames(400);
    expect(frames).toHaveLength(0);
    const calls = drawn.mock.calls.length;
    expect(calls).toBeGreaterThan(90);
    expect(calls).toBeLessThan(115);
  });

  it('pauses off screen and in a hidden tab, and carries on when it is back', () => {
    pretend(gl);
    mount({ act: 'lift' });
    onScreen(1);
    runFrames(10);
    onScreen(0);
    runFrames(5);
    expect(frames).toHaveLength(0);
    onScreen(1);
    expect(frames).toHaveLength(1);
    hidden = true;
    runFrames(5);
    expect(frames).toHaveLength(0);
    hidden = false;
    document.dispatchEvent(new Event('visibilitychange'));
    expect(frames).toHaveLength(1);
  });

  it('gives the drawn logo back when the graphics chip drops out', () => {
    pretend(gl);
    mount({ act: 'lift' });
    onScreen(1);
    host.querySelector('canvas').dispatchEvent(new Event('webglcontextlost'));
    expectFlat();
    expect(watcher.gone).toBe(true);
    expect(frames).toHaveLength(0);
  });

  it('shows one finished picture and no motion to people who asked for less motion', () => {
    pretend(gl);
    mount({ act: 'trust', still: true });
    window.dispatchEvent(new Event('pointermove'));
    expect(drawn).toHaveBeenCalledTimes(1);
    expect(frames).toHaveLength(0);
    expect(host.className).toBe('is-solid');
  });

  it('stays sharp when its size on the page changes', () => {
    pretend(gl);
    mount({ act: 'lift' });
    const canvas = host.querySelector('canvas');
    expect(canvas.width).toBe(210);
    Object.defineProperty(host, 'clientWidth', { value: 200, configurable: true });
    window.dispatchEvent(new Event('resize'));
    expect(canvas.width).toBe(280);
  });

  describe('under a mouse', () => {
    const TUCK_FRAMES = 121;
    const point = (target, type, at) => target.dispatchEvent(Object.assign(new Event(type, { bubbles: true }), { pointerId: 1, isPrimary: true, pointerType: 'mouse', button: 0, buttons: 1, clientX: 0, clientY: 0, ...at }));
    const framesDrawn = () => {
      const before = drawn.mock.calls.length;
      runFrames(400, 9000);
      return drawn.mock.calls.length - before;
    };
    const click = (button, keys) => {
      point(host, 'pointerdown', { button, ...keys });
      point(window, 'pointerup', { button, buttons: 0 });
    };
    beforeEach(() => {
      pretend(gl);
      mount({ act: 'lift' });
      onScreen(1);
      runFrames(400);
    });

    it('stays put while the mouse only moves across the page', () => {
      point(window, 'pointermove', { clientX: 900, clientY: 700, buttons: 0 });
      expect(frames).toHaveLength(0);
    });

    it.each([['middle', 1], ['right', 2], ['Control', 0, { ctrlKey: true }]])('does nothing on a %s click', (_name, button, keys) => {
      click(button, keys);
      expect(framesDrawn()).toBeLessThan(TUCK_FRAMES);
    });

    it('hides on a left click, even after a right click whose release was swallowed by the menu', () => {
      point(host, 'pointerdown', { button: 2, clientX: 40 });
      click(0);
      expect(framesDrawn()).toBeGreaterThanOrEqual(TUCK_FRAMES);
    });

    it('turns with a drag, and lets go once the button is up', () => {
      const spin = vi.spyOn(Math, 'tanh');
      point(host, 'pointerdown');
      point(window, 'pointermove', { clientX: 60 });
      expect(spin).toHaveBeenCalled();
      spin.mockClear();
      point(window, 'pointermove', { clientX: 90, buttons: 0 });
      point(window, 'pointermove', { clientX: 120, buttons: 1 });
      expect(spin).not.toHaveBeenCalled();
    });
  });

  it('leaves nothing behind when it is stopped', () => {
    pretend(gl);
    mount({ act: 'lift' });
    onScreen(1);
    stop();
    expectFlat();
    window.dispatchEvent(new Event('pointermove'));
    document.dispatchEvent(new Event('visibilitychange'));
    expect(frames).toHaveLength(0);
  });
});
