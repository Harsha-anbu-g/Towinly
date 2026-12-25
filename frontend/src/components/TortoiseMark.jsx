import { useEffect, useState } from 'react';
import { DRAW, CELLS, VIEWBOX, STROKE } from './tortoiseMarkPaths';
import { useLogoIntro } from './useLogoIntro';
import LogoStage from './logo3d/LogoStage';
import { tr } from '../i18n';

/**
 * The Towinly tortoise, as vector geometry rather than a raster.
 *
 * Traced from the original artwork (assets/logos/final logo.PNG) and verified
 * against it — mean edge error 0.91px on the artwork's own 1254px canvas. The
 * left half is mirrored about x=625, so the mark is exactly symmetric.
 *
 * The parts are separate paths because the intro draws them in sequence:
 * the shell outline, the two head halves, four legs, then the seven shell
 * segments (centre hexagon, then clockwise from the top).
 *
 * `animated` primes the hidden state (paths ready to draw); `running` triggers
 * the beats. They are split so the reveal can be held one frame past the page's
 * first paint — see IntroBrandLockup — which stops the draw from stuttering
 * while the landing deck is still doing its initial layout. The CSS in index.css
 * drives all the timing, so a static mark costs nothing.
 */
export default function TortoiseMark({
  size = 160, animated = false, running = false, title, className = '', ...rest
}) {
  const cls = ['tortoise-mark', animated && 'is-drawing', running && 'is-running', className]
    .filter(Boolean).join(' ');
  return (
    <svg
      viewBox={VIEWBOX}
      width={size}
      height={size}
      className={cls}
      role={title ? 'img' : 'presentation'}
      aria-label={title}
      aria-hidden={title ? undefined : 'true'}
      focusable="false"
      {...rest}
    >
      <g fill="none" stroke="var(--logo-green)" strokeWidth={STROKE}
         strokeLinecap="round" strokeLinejoin="round">
        {DRAW.map(([id, d]) => (
          <path
            key={id}
            className={`tm-draw tm-${id}`}
            /* the heart's cleft and its bottom point are mitred in the artwork;
               a round join can't reach them (measured: 484.5 vs the ink's 488) */
            {...(id === 'shell' ? { strokeLinejoin: 'miter', strokeMiterlimit: 4 } : null)}
            /* pathLength=1 lets the dash pattern be expressed as a fraction,
               so no JS has to measure the path at runtime */
            pathLength="1"
            d={d}
          />
        ))}
        {CELLS.map(([id, d], i) => (
          <path key={id} className={`tm-cell tm-${id}`} style={{ '--i': i }} d={d} />
        ))}
      </g>
    </svg>
  );
}

/**
 * Starts the draw-in beats once the page has settled: true a frame after the
 * main thread goes idle (700ms cap). Shared by every drawn tortoise so they
 * all start the same way.
 */
function useIntroRun(play) {
  const [running, setRunning] = useState(false);
  // Hold the beats until the main thread is IDLE — not a fixed couple of frames.
  // The landing deck (6 slides + images) does its heaviest layout/paint right
  // after mount; starting the stroke-draw into that contention is what made it
  // stutter. requestIdleCallback runs the draw only once that work has drained
  // (700ms hard cap so it never waits too long); one rAF then aligns it to a
  // frame boundary before the beats start.
  useEffect(() => {
    if (!play) return undefined;
    let idleId = 0;
    let timId = 0;
    let raf = 0;
    const begin = () => { raf = requestAnimationFrame(() => setRunning(true)); };
    if (typeof window.requestIdleCallback === 'function') {
      idleId = window.requestIdleCallback(begin, { timeout: 700 });
    } else {
      timId = window.setTimeout(begin, 250);
    }
    return () => {
      if (idleId && window.cancelIdleCallback) window.cancelIdleCallback(idleId);
      if (timId) clearTimeout(timId);
      if (raf) cancelAnimationFrame(raf);
    };
  }, [play]);
  return running;
}

/**
 * A large decorative tortoise that draws itself in, the same intro as the
 * landing page, every time its page opens. Reduced-motion visitors get the
 * finished mark. Fills its box; size it with `style`.
 */
export function DrawingTortoise({ className = '', style }) {
  const play = useLogoIntro();
  const running = useIntroRun(play);
  return (
    <TortoiseMark
      animated={play}
      running={running}
      className={className}
      style={{ width: '100%', height: '100%', ...style }}
    />
  );
}

/**
 * The hero lockup: the tortoise with "Towinly" under it, both on one centre
 * line. The tortoise draws itself in where it stands, then the name fades in;
 * nothing slides. Reduced-motion visitors get both finished and static.
 */
export function IntroBrandLockup({ wordStyle, size = 104, gap = 8 }) {
  const play = useLogoIntro();
  const running = useIntroRun(play);
  const [settled, setSettled] = useState(!play);

  return (
    <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: `${gap}px` }}>
      <LogoStage act="lift" size={size} ready={settled}>
        <TortoiseMark className="tortoise-lit" size="100%" animated={play} running={running} title={tr('Towinly tortoise logo')} />
      </LogoStage>
      <span
        className={play ? `logo-wordmark${running ? ' is-writing' : ''}` : undefined}
        style={wordStyle}
        onAnimationEnd={() => setSettled(true)}
      >
        {tr('Towinly')}
      </span>
    </div>
  );
}
