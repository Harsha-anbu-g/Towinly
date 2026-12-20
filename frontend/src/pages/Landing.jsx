import { useLayoutEffect, useRef } from 'react';
import { Link } from 'react-router-dom';
import { Armchair, HandHeart, Users } from 'lucide-react';
import { SECTIONS, HEADING, TEXT } from '../data/landingContent';
import { IntroBrandLockup } from '../components/TortoiseMark';
import LandingTrail from '../components/LandingTrail';
import SiteFooter from '../components/SiteFooter';
import LanguagePicker from '../components/LanguagePicker';
import { tr } from '../i18n';
import emphasize from '../i18n/emphasize';

// The landing page is one ordinary scrolling page (2026-12-19). Every large
// people site we studied puts the way in on the first screen, gives each side
// its own door, and ends in a footer; the old sideways seven-slide deck hid
// sign-up on slide 7. Top bar → hero → the story sections → footer, with the
// tortoise walking down the journey line on the right as you read.

const SERIF = `'Newsreader', Georgia, 'Times New Roman', serif`;
const SFD = `-apple-system, 'SF Pro Display', system-ui, sans-serif`;
const SF = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;

// Text links use blue-deep (4.6:1 on the canvas); sky text was 2.81:1.
const TEXT_LINK = {
  fontFamily: SF, fontSize: '16px', fontWeight: 600, color: 'var(--blue-deep)',
  textDecoration: 'none', padding: '0 4px', minHeight: '44px',
  display: 'inline-flex', alignItems: 'center', whiteSpace: 'nowrap',
};

// Each side's own door into sign-up; Register reads ?role= and opens on it.
const ROLE_DOORS = [
  { role: 'ELDER', label: () => tr('Elder'), Icon: Armchair },
  { role: 'HELPER', label: () => tr('Helper'), Icon: HandHeart },
  { role: 'FAMILY', label: () => tr('Family'), Icon: Users },
];

function TopBar() {
  return (
    <header className="landing-topbar">
      <Link to="/" style={{
        display: 'inline-flex', alignItems: 'center', gap: '8px', textDecoration: 'none',
        fontFamily: SFD, fontSize: '21px', fontWeight: 600, color: 'var(--ink)', letterSpacing: '-0.374px',
      }}>
        <img className="tortoise-lit" src="/tortoise-logo-alpha.png" alt="" style={{ width: 32, height: 32, objectFit: 'contain' }} />
        {tr('Towinly')}
      </Link>
      <nav aria-label={tr('Main')} style={{ display: 'inline-flex', alignItems: 'center', gap: '16px', marginLeft: 'auto', flexWrap: 'wrap' }}>
        <LanguagePicker />
        <Link to="/register" style={{
          ...TEXT_LINK, padding: '0 22px', borderRadius: '9999px',
          background: 'var(--action-fill)', color: 'var(--action-ink)',
        }}>
          {tr('Join')}
        </Link>
      </nav>
    </header>
  );
}

// A straight line with an arrow at each end and the logo's centre hexagon in
// the middle: two people, joined both ways, with Towinly between them.
// Stands in for "and" in the headline; screen readers hear "and".
function TwoWayArrow() {
  return (
    <svg viewBox="0 0 80 24" aria-hidden="true" focusable="false" style={{
      // Tailwind's base makes every svg a block; inline keeps the arrow in the line.
      display: 'inline-block', flexShrink: 0,
      width: '2.5em', height: '0.75em', margin: '0 0.3em', verticalAlign: '-0.05em',
      overflow: 'visible',
    }}>
      <g fill="none" stroke="var(--trust-gold)" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round">
        <path d="M2 12 H30 M8 6 L2 12 L8 18 M50 12 H78 M72 6 L78 12 L72 18" />
        <path d="M31 12 L35.5 4.2 H44.5 L49 12 L44.5 19.8 H35.5 Z" />
      </g>
    </svg>
  );
}

// Keeps the headline on ONE line at every screen width: measure it at the
// largest size, then shrink it just enough to fit its box.
const HEADLINE_MAX_PX = 38;
function useOneLine(ref) {
  useLayoutEffect(() => {
    const el = ref.current;
    if (!el || typeof ResizeObserver === 'undefined') return undefined;
    const fit = () => {
      el.style.fontSize = `${HEADLINE_MAX_PX}px`;
      const room = el.parentElement.clientWidth;
      const need = el.scrollWidth;
      if (need > room && need > 0) el.style.fontSize = `${Math.floor(HEADLINE_MAX_PX * room / need * 10) / 10}px`;
    };
    fit();
    // The serif font arrives after first paint and is wider than the fallback.
    document.fonts?.ready.then(fit);
    const ro = new ResizeObserver(fit);
    ro.observe(el.parentElement);
    return () => ro.disconnect();
  }, [ref]);
}

function Hero({ partRef }) {
  const headlineRef = useRef(null);
  useOneLine(headlineRef);
  return (
    <section ref={partRef} className="landing-hero" aria-labelledby="landing-hero-title">
      {/* Across the whole first screen: the brand line, then one line that says
          who meets whom, with a two-way arrow where the "and" was. */}
      <div className="landing-hero-head">
        <p style={{
          fontFamily: SERIF, fontSize: '22px', fontWeight: 400, color: 'var(--ink-slate)',
          letterSpacing: '-0.01em', margin: '0 0 10px',
        }}>
          {emphasize(tr('It takes *two* To Win.'), (part) => <span style={{ fontStyle: 'italic' }}>{part}</span>)}
        </p>
        <h1 ref={headlineRef} id="landing-hero-title" className="landing-hero-title" style={{
          fontFamily: SERIF, fontWeight: 400, color: 'var(--ink)',
          letterSpacing: '-0.02em', lineHeight: 1.15, margin: 0,
        }}>
          {tr('Grandparents')}
          <TwoWayArrow />
          <span className="sr-only"> {tr('and')} </span>
          {emphasize(tr('young helpers, connected by *trust*.'), (part) => <span style={{ color: 'var(--trust-gold)', fontStyle: 'italic' }}>{part}</span>)}
        </h1>
      </div>
      <div>
        <p style={{
          fontFamily: SF, fontSize: TEXT, color: 'var(--ink-2)', lineHeight: 1.6,
          maxWidth: '52ch', margin: '0 0 28px',
        }}>
          {tr('A place where elders connect with younger people for company and daily help, with a trust score and trust ladder that keeps every connection safe.')}
        </p>

        <p id="landing-role-label" style={{
          fontFamily: SF, fontSize: TEXT, fontWeight: 600, color: 'var(--ink)', margin: '0 0 10px',
        }}>
          {tr('First, who are you joining as?')}
        </p>
        <div role="group" aria-labelledby="landing-role-label" className="landing-roles">
          {ROLE_DOORS.map(({ role, label, Icon }) => (
            <Link key={role} to={`/register?role=${role}`} className="landing-role">
              <Icon size={18} strokeWidth={2} aria-hidden="true" />
              {label()}
            </Link>
          ))}
        </div>
        <p style={{ fontFamily: SF, fontSize: TEXT, color: 'var(--ink-slate)', margin: '16px 0 0' }}>
          {tr('Just want to see how it works?')}{' '}
          <Link to="/login" style={{ color: 'var(--blue-deep)', fontWeight: 600 }}>{tr('Try the demo')}</Link>
        </p>
      </div>

      {/* Where the photo was: the brand, playing its intro. */}
      <div className="landing-hero-brand">
        {/* The brand intro: the tortoise draws itself in, then "Towinly" wipes
            in and pushes it into place. Once per session; reduced-motion
            visitors get it finished. */}
        <IntroBrandLockup
          size={150}
          gap={10}
          wrapStyle={{ display: 'inline-flex', alignItems: 'center' }}
          wordStyle={{ fontFamily: SFD, fontSize: '52px', fontWeight: 600, color: 'var(--ink)', letterSpacing: '-1.2px' }}
        />
      </div>
    </section>
  );
}

export default function Landing() {
  const scrollerRef = useRef(null);
  const partsRef = useRef([]);
  const part = (i) => (el) => { partsRef.current[i] = el; };

  return (
    // This element is the page's scroll box: 100% of the app shell's scroll
    // area, so the sticky top bar sticks to it.
    <div ref={scrollerRef} className="landing-canvas landing-page">
      <TopBar />
      <main>
        <Hero partRef={part(0)} />
        {SECTIONS.map((s, i) => (
          <section key={s.id} ref={part(i + 1)} className="landing-section">
            <div style={{ maxWidth: s.wide ? '880px' : '760px', margin: '0 auto' }}>
              {s.render()}
            </div>
          </section>
        ))}
      </main>
      <SiteFooter style={{ padding: '24px 64px 32px 40px', borderTop: '1px solid var(--border)' }} />
      <LandingTrail scrollerRef={scrollerRef} partsRef={partsRef} count={SECTIONS.length + 1} />
    </div>
  );
}
