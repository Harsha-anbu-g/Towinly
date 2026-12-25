// Landing story: the copy for the sections under the hero on /.
// Landing.jsx renders each SECTIONS[i].render() as one band of a plain
// scrolling page (2026-12-19: the sideways deck became one page, like the
// large sites we studied; the hero lives in Landing.jsx).
//
// Typography carries the redesign: Newsreader (serif) at weight 400 for the big
// headings + the tagline, SF Pro for body. Warm canvas, warm hairline borders,
// no drop shadows. Sky-blue is reserved for actions (buttons, the trail); gold
// stays for "trust" words. Copy is deliberately plain (elder-first).


import {
  MessageCircle,
  BadgeCheck, TrendingUp, Star, Link2, Phone, Video, Share2, Coffee,
  Users, Eye, Bell,
} from 'lucide-react';
import { tr } from '../i18n';
import emphasize from '../i18n/emphasize';
import TortoiseMark from '../components/TortoiseMark';
import TrustShell from '../components/TrustShell';
import LogoStage from '../components/logo3d/LogoStage';

const SERIF = `'Newsreader', Georgia, 'Times New Roman', serif`;  // headings + tagline, weight 400
const SANS  = `-apple-system, 'SF Pro Display', system-ui, sans-serif`; // wordmark, labels, UI numerals
const SF    = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;    // body

const INK   = 'var(--ink)';
const SLATE = 'var(--ink-slate)';
const HAIR  = 'var(--border)';   // warm hairline for structural card borders
const BLUE  = 'var(--blue-teal)';         // interactive/semantic only
const SKY   = 'var(--blue)';
const WASH  = 'var(--blue-wash)';         // sky wash — trust chips only
const SKYLINE = 'var(--blue-soft)';       // sky hairline — trust chips only
const GOLD  = 'var(--trust-gold)';
const GOLD_TEXT = 'var(--gold-deep)';     // small (sub-19px-bold) gold text — AA on washes

// The front page uses two text sizes only (owner call 2026-12-20, "uniform the
// size"): every heading at HEADING, everything else at TEXT.
const HEADING = 'var(--heading)';
export const TEXT = 'var(--text-base)';

// ── Presentational helpers ───────────────────────────────────────────────
// Every section is built the same way, on the page's centre line: title, lead,
// one figure, one closing note.

function Title({ children }) {
  return (
    <h2 className="landing-title" style={{
      fontFamily: SERIF, fontSize: HEADING, fontWeight: 400, color: INK,
      letterSpacing: '-0.02em', lineHeight: 1.1, textWrap: 'balance', margin: '0 0 16px',
    }}>{children}</h2>
  );
}

function Lead({ children }) {
  return (
    <p style={{
      fontFamily: SF, fontSize: TEXT, color: SLATE, lineHeight: 1.6,
      maxWidth: '58ch', margin: '0 auto', textWrap: 'balance',
    }}>{children}</p>
  );
}

function Note({ children }) {
  return (
    <p style={{
      fontFamily: SF, fontSize: TEXT, color: 'var(--ink-2)', lineHeight: 1.6,
      maxWidth: '62ch', margin: '28px auto 0', textWrap: 'balance',
    }}>{children}</p>
  );
}

function Card({ title, badge, icon: Icon, children }) {
  return (
    <div style={{
      background: 'var(--canvas)', border: `1px solid ${HAIR}`,
      borderRadius: '14px', padding: '18px 20px 20px',
    }}>
      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '8px', minHeight: '30px', marginBottom: '6px' }}>
        <h3 style={{
          fontFamily: SANS, fontSize: TEXT, fontWeight: 600, color: INK, margin: 0,
          letterSpacing: '-0.2px', display: 'inline-flex', alignItems: 'center', gap: '8px',
        }}>
          <Icon size={16} strokeWidth={2.2} aria-hidden="true" style={{ color: SLATE, flexShrink: 0 }} />
          {title}
        </h3>
        {badge && (
          <span style={{
            fontFamily: SANS, fontSize: TEXT, fontWeight: 600, color: GOLD_TEXT,
            background: WASH, border: `1px solid ${SKYLINE}`, borderRadius: '9999px',
            padding: '1px 10px', whiteSpace: 'nowrap', flexShrink: 0,
          }}>{badge}</span>
        )}
      </div>
      <p style={{ fontFamily: SF, fontSize: TEXT, color: SLATE, lineHeight: 1.5, margin: 0, textWrap: 'balance' }}>
        {children}
      </p>
    </div>
  );
}

// Each ladder stage carries its own icon — the meaning at a glance (elders parse
// a phone glyph faster than the word). Sequence is shown by the rail itself.
const STAGE_ICONS = {
  'Just Connected': Link2,
  'Messaging': MessageCircle,
  'Phone Ready': Phone,
  'Video Ready': Video,
  'Social Media': Share2,
  'Ready to Meet': Coffee,
};

// Vertical trust journey — read top to bottom: the first step sits at the top
// and the eye walks down the ladder to the goal, "Fully Trusted", at the bottom.
// Each step is worth +1 (seven steps → +7, matching the Trust Ladder card).
// The sky wash + chips read as the trust theme (kept), goal node holds the mark.
function StageLadder({ stages }) {
  const ordered = stages;
  return (
    <div style={{ width: 'max-content', maxWidth: '100%', textAlign: 'left' }}>
      {ordered.map((s, i) => {
        const isGoal = i === ordered.length - 1;
        const isBottom = i === ordered.length - 1;
        const size = isGoal ? 44 : 34;
        return (
          <div key={s} style={{ display: 'flex', gap: '16px', alignItems: 'stretch' }}>
            {/* Rail: node + connector line down to the next node. */}
            <div style={{ width: '44px', display: 'flex', flexDirection: 'column', alignItems: 'center', flexShrink: 0 }}>
              <div className="ladder-node" style={{
                '--i': i, width: `${size}px`, height: `${size}px`, borderRadius: '50%',
                background: isGoal ? 'var(--canvas)' : WASH,
                border: isGoal ? `1px solid ${SKYLINE}` : `1.5px solid ${SKYLINE}`,
                display: 'flex', alignItems: 'center', justifyContent: 'center',
                fontFamily: SANS, fontSize: TEXT, fontWeight: 600,
                color: SLATE, flexShrink: 0,
              }}>
                {isGoal
                  ? <TortoiseMark size={28} />
                  : (() => { const I = STAGE_ICONS[s]; return I ? <I size={15} strokeWidth={2.2} /> : i + 1; })()}
              </div>
              {!isBottom && (
                <div style={{ flex: 1, width: '1.5px', minHeight: 'min(10px, var(--rung))', background: SKYLINE }} />
              )}
            </div>

            {/* Label, vertically centred on its node */}
            <div style={{
              flex: 1, minHeight: `${size}px`,
              display: 'flex', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'space-between', gap: '4px clamp(12px, 3vw, 32px)',
              paddingBottom: isBottom ? 0 : 'var(--rung)',
            }}>
              <span style={{
                fontFamily: isGoal ? SERIF : SF,
                fontSize: TEXT,
                fontWeight: isGoal ? 400 : 500,
                letterSpacing: isGoal ? '-0.01em' : 0,
                color: INK,
              }}>{tr(s)}</span>
              <span style={{
                fontFamily: SANS, fontSize: TEXT, fontWeight: 600, color: SLATE,
                background: WASH, border: `1px solid ${SKYLINE}`, borderRadius: '9999px',
                padding: '2px 9px', whiteSpace: 'nowrap', flexShrink: 0,
              }}><span style={{ color: GOLD_TEXT }}>+1</span>{' '}{tr('trust score')}</span>
            </div>
          </div>
        );
      })}
    </div>
  );
}

// ── The sections ─────────────────────────────────────────────────────
// Each section: { id, render() }

export const SECTIONS = [
  {
    id: 'trust',
    render: () => (
      <div>
        <Title>
          <span style={{ color: GOLD, display: 'inline-flex', alignItems: 'center', gap: '12px' }}>
            <TrustShell size={40} strokeWidth={1.6} aria-hidden="true" style={{ flexShrink: 0, width: 'max(40px, .87em)', height: 'max(40px, .87em)' }} />
            {tr('Trust Score')}
          </span>
        </Title>
        <Lead>
          {emphasize(tr('Letting someone new into your life is a big step. So every member has a *Trust Score*, visible to elders before they ever say yes.'), (part) => <span style={{ color: GOLD, fontWeight: 600 }}>{part}</span>)}
        </Lead>
        <div className="landing-cards">
          <Card title={tr('Profile')} badge="+3" icon={BadgeCheck}>
            {tr('A photo, a checked phone number, and an ID our team reviews.')}
          </Card>
          <Card title={tr('Trust Ladder')} badge="+7" icon={TrendingUp}>
            {tr('With each new person you climb the same seven steps, points earned as that friendship grows.')}
          </Card>
          <Card title={tr('Review')} badge="+5" icon={Star}>
            {tr('Star ratings from the people they have already helped.')}
          </Card>
        </div>
        <p style={{
          fontFamily: SF, fontSize: TEXT, fontWeight: 500, color: INK, lineHeight: 1.4,
          margin: '20px 0 0', fontVariantNumeric: 'tabular-nums',
        }}>
          3 + 7 + 5 = <strong style={{ color: GOLD, fontWeight: 700 }}>15</strong> {tr('points per connection')}
        </p>
        <Note>
          {emphasize(tr('Each person you help can earn you a *maximum of 15 points*, so your score grows with every help you finish.'), (part) => <strong style={{ color: INK }}>{part}</strong>)}{' '}
          {emphasize(tr('The higher your score, the *bigger the help* people trust you with.'), (part) => <strong style={{ color: GOLD_TEXT }}>{part}</strong>)}
        </Note>
      </div>
    ),
  },
  {
    id: 'rooting',
    render: () => (
      <div>
        <p style={{
          fontFamily: SERIF, fontSize: 'var(--motto)', color: SLATE,
          letterSpacing: '-0.01em', lineHeight: 1.3, margin: '0 0 6px', textWrap: 'balance',
        }}>
          {tr('Slow is smooth and smooth is fast.')}
        </p>
        <Title>
          {emphasize(tr('Rooting (*Trust* Ladder): how trust grows'), (part) => <span style={{ color: GOLD }}>{part}</span>)}
        </Title>
        <Lead>
          {tr('Like a tree growing roots, every friendship on Towinly grows slowly, through 7 simple stages.')}
        </Lead>
        <div className="landing-climb">
          <LogoStage act="trust" size="var(--climb-logo)">
            <TortoiseMark size="100%" />
          </LogoStage>
          <StageLadder stages={[
            'Just Connected', 'Messaging', 'Phone Ready', 'Video Ready',
            'Social Media', 'Ready to Meet', 'Fully Trusted',
          ]} />
        </div>
        <Note>
          {emphasize(tr('*Both people must agree to every step.* Nothing personal, like a phone number, is shared until trust has grown.'), (part) => <strong style={{ color: INK }}>{part}</strong>)}
        </Note>
      </div>
    ),
  },
  {
    id: 'family',
    render: () => (
      <div>
        <Title>{tr('Family can watch over')}</Title>
        <Lead>
          {tr('An elder can invite up to five family members to stay close and step in if they are ever needed.')}
        </Lead>
        <div className="landing-cards">
          <Card title={tr('See the journey')} icon={Eye}>
            {tr('Watch each friendship climb its seven steps.')}
          </Card>
          <Card title={tr('Hear right away')} icon={Bell}>
            {tr('Alerts the moment something needs attention.')}
          </Card>
          <Card title={tr('Help decide')} icon={Users}>
            {tr('Look at a new helper and share their view.')}
          </Card>
        </div>
        <Note>
          {tr('The elder is always in charge. One switch turns family sharing on or off, at any time.')}
        </Note>
      </div>
    ),
  },
];
