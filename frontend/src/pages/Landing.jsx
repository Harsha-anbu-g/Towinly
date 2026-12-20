import { useRef } from 'react';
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
        <Link to="/register?role=HELPER" className="landing-for-helpers" style={TEXT_LINK}>
          {tr('For helpers')}
        </Link>
        <Link to="/login" style={TEXT_LINK}>{tr('Log in')}</Link>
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

function Hero({ partRef }) {
  return (
    <section ref={partRef} className="landing-hero" aria-labelledby="landing-hero-title">
      <div>
        <h1 id="landing-hero-title" className="landing-title" style={{
          fontFamily: SERIF, fontSize: HEADING, fontWeight: 400, color: 'var(--ink)',
          letterSpacing: '-0.02em', lineHeight: 1.05, margin: '0 0 18px',
          maxWidth: '14ch', textWrap: 'balance',
        }}>
          {emphasize(tr('It takes *two* To Win.'), (part) => <span style={{ fontStyle: 'italic' }}>{part}</span>)}
        </h1>
        <p className="landing-lead" style={{
          fontFamily: SF, fontSize: TEXT, fontWeight: 500, color: 'var(--ink-slate)', margin: '0 0 12px',
        }}>
          {emphasize(tr('Connecting generations, building *trust*.'), (part) => <span style={{ color: 'var(--trust-gold)', fontWeight: 600 }}>{part}</span>)}
        </p>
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
