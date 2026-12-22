import { tr } from '../i18n';
const TRUST = 'var(--ink-slate)';

const TIER_COLORS = {
  // Top tier earns the leaf-green achievement color (matches "Fully Trusted").
  'Community Champion': { bg: 'var(--grey-fill)', color: 'var(--green-deep)', border: 'var(--green-line)' },
  'Highly Trusted':     { bg: 'var(--grey-fill)', color: TRUST, border: 'var(--hairline-2)' },
  'Reliable':           { bg: 'var(--grey-fill)', color: TRUST, border: 'var(--hairline-2)' },
  'Getting Started':    { bg: 'var(--grey-fill)', color: TRUST, border: 'var(--hairline-2)' },
  'New Member':         { bg: 'var(--grey-fill)', color: 'var(--ink-4)', border: 'var(--hairline-2)' },
};

export default function TrustBadge({ tier, score }) {
  const c = TIER_COLORS[tier] ?? TIER_COLORS['New Member'];
  return (
    <span
      style={{
        background: c.bg,
        color: c.color,
        border: `1px solid ${c.border}`,
        fontSize: '13px',
        fontWeight: 600,
        fontFamily: 'var(--font-body)',
        padding: '2px 8px',
        borderRadius: '9999px',
        letterSpacing: '0.1px',
        display: 'inline-flex',
        alignItems: 'center',
        gap: '4px',
      }}
    >
      {tier ? tr(tier) : tr('New Member')}
      {/* The number carries its unit (audit 2026-11-17: "24" alone meant nothing),
          and full colour: 55% opacity dropped this 13px text under 4.5:1. */}
      {score != null && <span style={{ fontWeight: 400 }}>· {score === 1 ? tr('1 pt') : tr('{score} pts', { score })}</span>}
    </span>
  );
}
