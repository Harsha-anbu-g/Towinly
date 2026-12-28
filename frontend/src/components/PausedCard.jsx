import { useState } from 'react';
import { resumeTrustSteps } from '../api/connections';
import { useToast } from '../context/useToast';
import PersonLink from './PersonLink';
import Avatar from './ui/Avatar';
import { tr } from '../i18n';

/** The one way back from a break: turns trust steps and messages on again. */
export function ResumeButton({ connectionId, onResumed }) {
  const { toast } = useToast();
  const [busy, setBusy] = useState(false);

  async function resume() {
    setBusy(true);
    try {
      await resumeTrustSteps(connectionId);
      toast.success(tr('Welcome back. Trust steps and messages are on again.'));
      await onResumed();
    } catch (err) {
      toast.error(err?.response?.data?.message || tr('Could not resume right now. Please try again.'));
    } finally {
      setBusy(false);
    }
  }

  return (
    <button type="button" onClick={resume} disabled={busy} className="ghost-btn" style={{ minHeight: '44px' }}>
      {busy ? tr('Resuming…') : tr('Resume')}
    </button>
  );
}

/** A friendship on a break stays on the dashboard, with Resume beside it. */
export default function PausedCard({ conn, onResumed }) {
  return (
    <div style={{
      background: 'var(--canvas)', borderRadius: '18px', padding: '22px', border: '1px solid var(--border)',
      display: 'flex', alignItems: 'center', gap: '14px', flexWrap: 'wrap',
    }}>
      <PersonLink userId={conn.otherUserId} photo>
        <Avatar name={conn.otherUserName} photoUrl={conn.otherUserPhotoUrl} size={48} />
      </PersonLink>
      <div style={{ flex: '1 1 180px', minWidth: 0 }}>
        <p style={{ fontFamily: 'var(--font-display)', fontSize: 'var(--text-lg)', letterSpacing: '-0.02em', color: 'var(--ink)', margin: 0 }}>
          <PersonLink userId={conn.otherUserId}>{conn.otherUserName || tr('User')}</PersonLink>
        </p>
        <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', lineHeight: 1.5, margin: '2px 0 0' }}>
          {tr('On a break. Trust steps and messages are paused.')}
        </p>
      </div>
      <ResumeButton connectionId={conn.id} onResumed={onResumed} />
    </div>
  );
}
