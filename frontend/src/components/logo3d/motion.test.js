import { describe, expect, it } from 'vitest';
import { ACTS, createMotion } from './motion';

const DRAWN_INTRO_MS = 3110;
const FRAME_MS = 1000 / 60;

function play(motion, ms, from = 1000) {
  let last = motion.step(from);
  for (let now = from + FRAME_MS; last.moving && now <= from + ms; now += FRAME_MS) last = motion.step(now);
  return last;
}
const framesOf = ({ at, length }) => Array.from({ length: Math.ceil(length / FRAME_MS) + 1 }, (_, i) => at(i * FRAME_MS));

describe('3D logo motion', () => {
  it.each(['lift', 'trust'])('%s starts exactly on the drawn logo, flat', (act) => {
    expect([...createMotion(ACTS[act]).pose().rise].every((height) => height === 0)).toBe(true);
  });

  it.each(Object.keys(ACTS))('%s changes only how raised the logo looks: it has no turn, tilt or slide to play', (act) => {
    framesOf(ACTS[act]).forEach((frame) => expect(Object.keys(frame)).toEqual(['rise']));
  });

  it.each(Object.keys(ACTS))('%s only ever rises, so nothing shakes', (act) => {
    framesOf(ACTS[act]).reduce((before, { rise }) => {
      rise.forEach((height, part) => expect(height).toBeGreaterThanOrEqual(before[part]));
      return rise;
    }, new Float32Array(13));
  });

  it.each(Object.keys(ACTS))('%s comes to a full stop and asks for no more frames', (act) => {
    const end = play(createMotion(ACTS[act]), ACTS[act].length + 200);
    expect(end.moving).toBe(false);
    expect([...end.frame.rise].every((height) => height === 1)).toBe(true);
  });

  it('finishes the drawing and the lift within five seconds', () => {
    expect(DRAWN_INTRO_MS + ACTS.lift.length).toBeLessThan(5000);
    expect(ACTS.trust.length).toBeLessThan(5000);
  });

  it('fills one plate per trust step, in order', () => {
    const plates = (t) => [...ACTS.trust.at(t).rise].slice(1, 8).filter((height) => height === 1).length;
    expect([0, 1, 2, 3, 4, 5, 6, 7].map((step) => plates(330 + step * 300))).toEqual([0, 1, 2, 3, 4, 5, 6, 7]);
  });

  it('carries on where it was after a pause instead of jumping', () => {
    const motion = createMotion(ACTS.lift);
    play(motion, 300);
    const before = motion.pose().rise[0];
    const { frame } = motion.step(600000);
    expect(frame.rise[0] - before).toBeLessThan(0.35);
  });

  it('shows the finished logo at once when asked to keep still', () => {
    const motion = createMotion(ACTS.trust);
    motion.finish();
    expect([...motion.pose().rise].every((height) => height === 1)).toBe(true);
  });
});
