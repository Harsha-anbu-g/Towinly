const DEG = Math.PI / 180;
const PLATES = [1, 2, 3, 4, 5, 6, 7];
const LEGS = [9, 10, 11, 12];
const HEAD = 8;
const REST = { yaw: 0, pitch: 12 * DEG };
const WIDEST = 24 * DEG;
const SHY_MS = 2000;

const clamp = (x, lo = 0, hi = 1) => Math.min(hi, Math.max(lo, x));
const easeOff = (angle) => WIDEST * Math.tanh(angle / WIDEST);

function bezier(x1, y1, x2, y2) {
  const at = (a, b, t) => ((1 - 3 * b + 3 * a) * t + (3 * b - 6 * a)) * t * t + 3 * a * t;
  return (x) => {
    if (x <= 0 || x >= 1) return clamp(x);
    let lo = 0;
    let hi = 1;
    for (let i = 0; i < 18; i++) {
      const mid = (lo + hi) / 2;
      if (at(x1, x2, mid) < x) lo = mid;
      else hi = mid;
    }
    return at(y1, y2, (lo + hi) / 2);
  };
}

const draw = bezier(0.77, 0, 0.175, 1);
const arrive = bezier(0.23, 1, 0.32, 1);
const beat = (t, delay, length, ease) => ease(clamp((t - delay) / length));

function lift(t) {
  const rise = new Float32Array(13);
  rise[0] = beat(t, 0, 760, draw);
  PLATES.forEach((part, i) => { rise[part] = beat(t, 200 + i * 75, 460, arrive); });
  LEGS.forEach((part) => { rise[part] = beat(t, 90, 780, draw); });
  rise[HEAD] = beat(t, 200, 760, draw);
  const turn = beat(t, 620, 1080, draw);
  return { rise, yaw: REST.yaw * turn, pitch: REST.pitch * turn, headYaw: 0, headPitch: 0, tuckHead: 0, tuckLegs: 0 };
}

function trust(t) {
  const rise = new Float32Array(13).fill(beat(t, 0, 420, draw));
  PLATES.forEach((part, i) => { rise[part] = beat(t, 200 + i * 300, 420, arrive); });
  const turn = beat(t, 0, 700, draw);
  return {
    rise,
    yaw: REST.yaw * turn,
    pitch: REST.pitch * turn,
    headYaw: 0,
    headPitch: 0,
    tuckHead: t < 2500 ? beat(t, 0, 300, arrive) : 1 - beat(t, 2500, 900, arrive),
    tuckLegs: t < 2650 ? beat(t, 0, 300, arrive) : 1 - beat(t, 2650, 800, arrive),
  };
}

function greet(t) {
  return { rise: new Float32Array(13).fill(1), ...REST, headYaw: 0, headPitch: 0, tuckHead: 1 - beat(t, 350, 900, arrive), tuckLegs: 1 - beat(t, 650, 800, arrive) };
}

export const ACTS = {
  lift: { at: lift, length: 1700 },
  trust: { at: trust, length: 3450 },
  greet: { at: greet, length: 1450 },
};

const shy = (t) => ({
  tuckHead: t < 800 ? beat(t, 0, 200, arrive) : 1 - beat(t, 800, 900, draw),
  tuckLegs: t < 1000 ? beat(t, 40, 200, arrive) : 1 - beat(t, 1000, 900, draw),
});

export function createMotion({ at, length }) {
  let clock = 0;
  let last = 0;
  let hiding = SHY_MS;
  let springs = [70, 70, 150, 150].map((pull) => ({ pull, at: 0, speed: 0, goal: 0 }));
  const aim = (...goals) => { springs = springs.map((spring, i) => ({ ...spring, goal: goals[i] })); };

  const settle = (spring, seconds) => {
    let { at: place, speed } = spring;
    for (let i = 0; i < 4; i++) {
      speed += (spring.pull * (spring.goal - place) - 2 * Math.sqrt(spring.pull) * speed) * (seconds / 4);
      place += speed * (seconds / 4);
    }
    const still = Math.abs(spring.goal - place) < 0.0004 && Math.abs(speed) < 0.0008;
    return still ? { ...spring, at: spring.goal, speed: 0 } : { ...spring, at: place, speed };
  };

  const pose = () => {
    const base = at(clock);
    const [yaw, pitch, headYaw, headPitch] = springs.map((spring) => spring.at);
    const tucked = shy(hiding);
    return {
      ...base,
      yaw: base.yaw + yaw,
      pitch: base.pitch + pitch,
      headYaw,
      headPitch,
      tuckHead: Math.max(base.tuckHead, tucked.tuckHead),
      tuckLegs: Math.max(base.tuckLegs, tucked.tuckLegs),
    };
  };

  return {
    pose,
    finish() { clock = length; },
    home() { aim(0, 0, 0, 0); },
    spin(turns) {
      const yaw = easeOff(REST.yaw + turns * 50 * DEG) - easeOff(REST.yaw);
      aim(yaw, 0, yaw * 0.3, 0);
    },
    hide() {
      if (clock >= length && hiding >= SHY_MS) hiding = 0;
    },
    step(now) {
      const passed = last ? Math.min(now - last, 48) : 0;
      clock = Math.min(clock + passed, length);
      hiding = Math.min(hiding + passed, SHY_MS);
      springs = springs.map((spring) => settle(spring, passed / 1000));
      const moving = !last || clock < length || hiding < SHY_MS || springs.some((spring) => spring.at !== spring.goal || spring.speed);
      last = moving ? now : 0;
      return { frame: pose(), moving };
    },
  };
}
