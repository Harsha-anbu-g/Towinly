import { useState } from 'react';
import { setFamilyVisibility } from '../api/connections';
import { useToast } from '../context/useToast';
import { tr } from '../i18n';
import PersonLink from './PersonLink';

const SFT = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;

/* Motion rule: <300ms, custom curve, transform/opacity only (the knob slides
   with translateX; the track color swap is a non-animated paint).
   prefers-reduced-motion → gentler (shorter), not zero. */
const EASE = 'cubic-bezier(0.23, 1, 0.32, 1)';

/**
 * US-011 — the elder's per-friendship family visibility switch.
 * Rendered ONLY on the elder's side of a connection (ElderDashboard card);
 * helpers never get this control. Default off (kept private).
 */
export default function FamilyShareToggle({ connectionId, shared: initialShared = false, person, onSaved }) {
  const { toast } = useToast();
  const [shared, setShared] = useState(Boolean(initialShared));
  const [saving, setSaving] = useState(false);

  const reduceMotion =
    typeof window !== 'undefined' &&
    window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
  const knobTransition = `transform ${reduceMotion ? 60 : 160}ms ${EASE}`;

  const flip = async () => {
    if (saving) return;
    const next = !shared;
    setShared(next); // optimistic — rolled back on failure
    setSaving(true);
    try {
      await setFamilyVisibility(connectionId, { shared: next });
      onSaved?.(next);
    } catch {
      setShared(!next);
      toast.error(tr("Couldn't save that change. Please try again."));
    } finally {
      setSaving(false);
    }
  };

  const nameId = `share-${connectionId}`;

  return (
    <>
    {person && (
      <p id={nameId} style={{ fontFamily: SFT, fontSize: '16px', fontWeight: 600, color: 'var(--ink)', lineHeight: 1.35, margin: 0 }}>
        <PersonLink userId={person.id}>{person.name}</PersonLink>
      </p>
    )}
    <button
      type="button"
      role="switch"
      aria-checked={shared}
      aria-label={person ? undefined : tr('Let my family see this friendship')}
      aria-labelledby={person ? nameId : undefined}
      aria-describedby={person ? `${nameId}-now` : undefined}
      onClick={flip}
      disabled={saving}
      style={{
        display: 'flex', width: '100%', alignItems: 'center', justifyContent: 'space-between',
        // A plain row, like a settings row, never a box inside the card it
        // sits in (UI/UX audit 2026-11-17: card in card). The page around it
        // draws the dividing line, so a name and its switch stay one row.
        gap: '12px', minHeight: '44px', padding: '4px 0',
        background: 'none', border: 'none', borderRadius: 0,
        cursor: saving ? 'wait' : 'pointer', fontFamily: SFT, textAlign: 'left',
      }}
    >
      <span style={{ minWidth: 0 }}>
        {!person && (
          <span style={{ display: 'block', fontSize: '16px', fontWeight: 600, color: 'var(--ink)', lineHeight: 1.35 }}>
            {tr('Share with family: let them see this friendship')}
          </span>
        )}
        <span id={`${nameId}-now`} style={{ display: 'block', fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', lineHeight: 1.4, marginTop: '2px' }}>
          {shared
            ? tr('Your family can see how this friendship is going. They cannot change anything here.')
            : tr('Kept private from family. Only you can change this.')}
        </span>
      </span>
      {/* Track + knob — same geometry as the NavBar night-mode switch. */}
      <span aria-hidden="true" style={{
        display: 'inline-flex', alignItems: 'center', flexShrink: 0,
        width: 40, height: 24, padding: 3, borderRadius: 9999, boxSizing: 'content-box',
        background: shared ? 'var(--blue)' : 'var(--slate-soft)',
      }}>
        <span style={{
          width: 18, height: 18, borderRadius: '50%', background: 'var(--canvas)',
          transform: shared ? 'translateX(16px)' : 'translateX(0)',
          transition: knobTransition,
        }} />
      </span>
    </button>
    </>
  );
}
