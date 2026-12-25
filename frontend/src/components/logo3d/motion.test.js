import { describe, expect, it } from 'vitest';
import { ACTS, createMotion } from './motion';

const DEG = Math.PI / 180;
const DRAWN_INTRO_MS = 3110;
const FRAME_MS = 1000 / 60;

function play(motion, ms, from = 1000) {
  let last = motion.step(from);
  for (let now = from + FRAME_MS; last.moving && now <= from + ms; now += FRAME_MS) last = motion.step(now);
  return last;
}

const settled = (act) => {
  const motion = createMotion(ACTS[act]);
  play(motion, ACTS[act].length + 200);
  return motion;
};

describe('3D logo motion', () => {
  it.each(['lift', 'trust'])('%s starts exactly on the drawn logo: flat, facing front, nothing tucked in', (act) => {
    const { rise, yaw, pitch, tuckHead, tuckLegs } = createMotion(ACTS[act]).pose();
    expect([...rise].every((height) => height === 0)).toBe(true);
    expect({ yaw: Math.abs(yaw), pitch, tuckHead, tuckLegs }).toEqual({ yaw: 0, pitch: 0, tuckHead: 0, tuckLegs: 0 });
  });

  it.each(Object.keys(ACTS))('%s comes to a full stop and asks for no more frames', (act) => {
    const motion = createMotion(ACTS[act]);
    const end = play(motion, ACTS[act].length + 200);
    expect(end.moving).toBe(false);
    expect([...end.frame.rise].every((height) => height === 1)).toBe(true);
    expect(end.frame.tuckHead).toBe(0);
    expect(end.frame.tuckLegs).toBe(0);
  });

  it('finishes the drawing and the lift within five seconds', () => {
    expect(DRAWN_INTRO_MS + ACTS.lift.length).toBeLessThan(5000);
    expect(ACTS.trust.length).toBeLessThan(5000);
  });

  it('fills one plate per trust step, in order, before the tortoise comes out', () => {
    const plates = (t) => [...ACTS.trust.at(t).rise].slice(1, 8).filter((height) => height === 1).length;
    expect([0, 1, 2, 3, 4, 5, 6, 7].map((step) => plates(330 + step * 300))).toEqual([0, 1, 2, 3, 4, 5, 6, 7]);
    expect([330, 2420].map((t) => ACTS.trust.at(t).tuckHead)).toEqual([1, 1]);
    expect(ACTS.trust.at(ACTS.trust.length).tuckHead).toBe(0);
  });

  it.each(Object.keys(ACTS))('%s ends facing straight ahead, so the logo sits dead centre', (act) => {
    const { yaw, headYaw } = settled(act).pose();
    expect([yaw, headYaw]).toEqual([0, 0]);
  });

  it.each([
    ['a finger drags far left', (motion) => motion.spin(-9)],
    ['a finger drags far right', (motion) => motion.spin(9)],
  ])('keeps the green edge of the shell in view when %s', (_when, turn) => {
    const motion = settled('lift');
    turn(motion);
    const { frame } = play(motion, 3000, 9000);
    expect(Math.abs(frame.yaw)).toBeLessThanOrEqual(26 * DEG);
    expect(Math.abs(frame.pitch)).toBeLessThanOrEqual(17.1 * DEG);
  });

  it('comes back to rest after a finger drag', () => {
    const motion = settled('lift');
    const rest = motion.pose().yaw;
    motion.spin(0.8);
    expect(play(motion, 2000, 9000).frame.yaw).toBeGreaterThan(rest + 20 * DEG);
    motion.home();
    const back = play(motion, 4000, 20000);
    expect(back.moving).toBe(false);
    expect(back.frame.yaw).toBeCloseTo(rest, 5);
  });

  it('hides when tapped, then peeks back out by itself', () => {
    const motion = settled('lift');
    motion.hide();
    expect(play(motion, 500, 9000).frame.tuckHead).toBe(1);
    const back = play(motion, 2500, 9600);
    expect(back.frame.tuckHead).toBe(0);
    expect(back.moving).toBe(false);
  });

  it('ignores a tap while it is still lifting', () => {
    const motion = createMotion(ACTS.lift);
    play(motion, 400);
    motion.hide();
    expect(motion.pose().tuckHead).toBe(0);
  });

  it('carries on where it was after a pause instead of jumping', () => {
    const motion = createMotion(ACTS.lift);
    play(motion, 300);
    const before = motion.pose().rise[0];
    const { frame } = motion.step(600000);
    expect(frame.rise[0] - before).toBeLessThan(0.35);
  });

  it('shows the finished pose at once when asked to keep still', () => {
    const motion = createMotion(ACTS.trust);
    motion.finish();
    expect([...motion.pose().rise].every((height) => height === 1)).toBe(true);
    expect(motion.pose().tuckHead).toBe(0);
  });
});
