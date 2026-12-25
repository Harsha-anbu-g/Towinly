import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { IntroBrandLockup } from '../TortoiseMark';
import LogoStage from './LogoStage';

vi.hoisted(() => {
  const AnimationEvent = class extends Event {
    constructor(type, init = {}) {
      super(type, init);
      this.animationName = init.animationName;
    }
  };
  window.AnimationEvent = AnimationEvent;
  document.defaultView.AnimationEvent = AnimationEvent;
});

const stop = vi.fn();
const mountStage = vi.fn(() => stop);
vi.mock('./stage', () => ({ mountStage: (...args) => mountStage(...args) }));

const seen = [];
class Watcher {
  constructor(report) { this.report = report; seen.push(this); }
  observe() {}
  disconnect() { this.gone = true; }
}
const scrollIntoView = () => act(async () => { seen.filter((w) => !w.gone).forEach((w) => w.report([{ isIntersecting: true }])); });

let still = false;
let heard = [];
const askForLessMotion = () => act(async () => { still = true; heard.forEach((run) => run()); });
beforeEach(() => {
  still = false;
  heard = [];
  seen.length = 0;
  vi.stubGlobal('IntersectionObserver', Watcher);
  vi.stubGlobal('WebGLRenderingContext', class {});
  vi.stubGlobal('matchMedia', (query) => ({ matches: still && query.includes('reduced-motion'), addEventListener: (_name, run) => heard.push(run), removeEventListener() {} }));
  vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockReturnValue(150);
  vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockReturnValue({ top: 5000, bottom: 5150, width: 150 });
  mountStage.mockClear();
  stop.mockClear();
});
afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

const drawn = <svg role="img" aria-label="Towinly tortoise logo" />;

describe('LogoStage', () => {
  it('keeps the drawn logo, and starts nothing, where 3D is not available', async () => {
    vi.stubGlobal('WebGLRenderingContext', undefined);
    render(<LogoStage act="trust" size={148}>{drawn}</LogoStage>);
    expect(screen.getByRole('img', { name: 'Towinly tortoise logo' })).toBeInTheDocument();
    expect(seen).toHaveLength(0);
  });

  it('loads nothing for a logo hidden on this screen size, until a wider window shows it', async () => {
    vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockReturnValue(0);
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockReturnValue({ top: 0, bottom: 0, width: 0 });
    render(<LogoStage act="lift" size={148}>{drawn}</LogoStage>);
    await act(async () => { seen.forEach((w) => w.report([{ isIntersecting: false }])); });
    expect(mountStage).not.toHaveBeenCalled();
    await scrollIntoView();
    await waitFor(() => expect(mountStage).toHaveBeenCalledTimes(1));
  });

  it('waits until the logo is on screen before it loads anything', async () => {
    render(<LogoStage act="trust" size={148}>{drawn}</LogoStage>);
    expect(mountStage).not.toHaveBeenCalled();
    await scrollIntoView();
    await waitFor(() => expect(mountStage).toHaveBeenCalledWith(expect.any(HTMLElement), { act: 'trust', still: false }));
  });

  it('shows the finished pose, without motion, to people who asked for less motion', async () => {
    still = true;
    render(<LogoStage act="trust" size={148}>{drawn}</LogoStage>);
    await scrollIntoView();
    await waitFor(() => expect(mountStage).toHaveBeenCalledWith(expect.any(HTMLElement), { act: 'trust', still: true }));
  });

  it('stands still as soon as someone asks for less motion while the page is open', async () => {
    render(<LogoStage act="trust" size={148}>{drawn}</LogoStage>);
    await scrollIntoView();
    await waitFor(() => expect(mountStage).toHaveBeenCalledTimes(1));
    await askForLessMotion();
    await scrollIntoView();
    expect(stop).toHaveBeenCalledTimes(1);
    await waitFor(() => expect(mountStage).toHaveBeenLastCalledWith(expect.any(HTMLElement), { act: 'trust', still: true }));
  });

  it('cleans up when the page closes', async () => {
    const { unmount } = render(<LogoStage act="trust" size={148}>{drawn}</LogoStage>);
    await scrollIntoView();
    await waitFor(() => expect(mountStage).toHaveBeenCalled());
    unmount();
    expect(stop).toHaveBeenCalledTimes(1);
  });

  it('never mounts on a page that has already closed', async () => {
    const { unmount } = render(<LogoStage act="trust" size={148}>{drawn}</LogoStage>);
    const watcher = seen[0];
    unmount();
    await act(async () => { watcher.report([{ isIntersecting: true }]); });
    expect(mountStage).not.toHaveBeenCalled();
  });
});

describe('the brand lockup', () => {
  it('turns solid only after the drawn intro has finished', async () => {
    render(<IntroBrandLockup size={150} />);
    await scrollIntoView();
    const mark = screen.getByRole('img', { name: 'Towinly tortoise logo' });
    fireEvent.animationEnd(mark, { animationName: 'intro-draw' });
    expect(mountStage).not.toHaveBeenCalled();
    fireEvent.animationEnd(screen.getByText('Towinly'), { animationName: 'intro-wordmark' });
    await scrollIntoView();
    await waitFor(() => expect(mountStage).toHaveBeenCalledWith(expect.any(HTMLElement), { act: 'lift', still: false }));
  });

  it('stands the name under the tortoise, so neither has to slide aside', () => {
    render(<IntroBrandLockup size={150} />);
    const lockup = screen.getByText('Towinly').parentElement;
    expect(lockup).toHaveStyle({ flexDirection: 'column', alignItems: 'center' });
    expect(screen.getByRole('img', { name: 'Towinly tortoise logo' }).style.transform).toBe('');
  });

  it('shows the finished 3D logo, without the intro, to people who asked for less motion', async () => {
    still = true;
    render(<IntroBrandLockup size={150} />);
    await scrollIntoView();
    await waitFor(() => expect(mountStage).toHaveBeenCalledWith(expect.any(HTMLElement), { act: 'lift', still: true }));
    expect(screen.getByRole('img', { name: 'Towinly tortoise logo' })).toBeInTheDocument();
  });
});
