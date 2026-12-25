import { useState } from 'react';
import { setTownHidden } from '../api/profile';
import { tr } from '../i18n';

/** Lets a person keep their town off the card and profile other people see. */
export default function TownSwitch({ hidden, onSaved }) {
  const [saving, setSaving] = useState(false);
  const [failed, setFailed] = useState(false);

  async function flip() {
    if (saving) return;
    setSaving(true);
    setFailed(false);
    try {
      await setTownHidden(!hidden);
      onSaved(!hidden);
    } catch {
      setFailed(true);
    } finally {
      setSaving(false);
    }
  }

  return (
    <>
      <button type="button" role="switch" aria-checked={!hidden} onClick={flip} aria-disabled={saving} style={{
        display: 'flex', width: '100%', alignItems: 'center', justifyContent: 'space-between', gap: '12px',
        minHeight: '44px', marginTop: '10px', padding: '4px 0', background: 'none', border: 'none',
        cursor: saving ? 'wait' : 'pointer', fontFamily: 'inherit', textAlign: 'left',
      }}>
        <span style={{ minWidth: 0 }}>
          <span style={{ display: 'block', fontSize: '16px', color: 'var(--ink)' }}>{tr('Show my town to others')}</span>
          <span style={{ display: 'block', fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', lineHeight: 1.4, marginTop: '2px' }}>
            {hidden ? tr('Hidden. Others still see how far away you are.') : tr('Your town shows on your card and profile.')}
          </span>
        </span>
        <span aria-hidden="true" style={{
          display: 'inline-flex', alignItems: 'center', flexShrink: 0, boxSizing: 'content-box',
          width: 40, height: 24, padding: 3, borderRadius: 9999,
          background: hidden ? 'var(--slate-soft)' : 'var(--blue)',
        }}>
          <span style={{
            width: 18, height: 18, borderRadius: '50%', background: 'var(--canvas)',
            transform: hidden ? 'translateX(0)' : 'translateX(22px)',
            transition: 'transform 160ms cubic-bezier(0.23, 1, 0.32, 1)',
          }} />
        </span>
      </button>
      {failed && (
        <p role="alert" style={{ fontSize: 'var(--text-sm)', color: 'var(--red-error)', margin: '4px 0 0' }}>
          {tr("Couldn't save that change. Please try again.")}
        </p>
      )}
    </>
  );
}
