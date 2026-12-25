import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import NavBar from '../components/NavBar';
import LoadFailed from '../components/LoadFailed';
import ConfirmDialog from '../components/ConfirmDialog';
import Avatar from '../components/ui/Avatar';
import { useToast } from '../context/useToast';
import { listBlockedPeople, unblockPerson } from '../api/blocks';
import { tr } from '../i18n';

const CARD = { background: 'var(--canvas)', border: '1px solid var(--border)', borderRadius: '18px', padding: '8px 20px' };

export default function BlockedPeople() {
  const { toast } = useToast();
  const [people, setPeople] = useState(null);
  const [failed, setFailed] = useState(false);
  const [asking, setAsking] = useState(null);
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => {
    listBlockedPeople()
      .then(rows => { setPeople(rows); setFailed(false); })
      .catch(() => setFailed(true));
  }, []);

  useEffect(() => { load(); }, [load]);

  async function unblock() {
    setBusy(true);
    try {
      await unblockPerson(asking.userId);
      setPeople(rows => rows.filter(p => p.userId !== asking.userId));
      toast.info(asking.name ? tr('{value} can appear again.', { value: asking.name }) : tr('They can appear again.'));
      setAsking(null);
    } catch {
      toast.error(tr('Could not unblock right now. Please try again.'));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)' }}>
      <NavBar />
      <main style={{ maxWidth: '640px', margin: '0 auto', padding: '24px 20px 80px' }}>
        <Link to="/profile" style={{ display: 'inline-flex', alignItems: 'center', minHeight: '44px', color: 'var(--blue-deep)', fontWeight: 600, fontSize: 'var(--text-sm)', textDecoration: 'none' }}>
          ‹ {tr('Profile')}
        </Link>
        <h1 style={{ fontSize: 'var(--text-xl)', margin: '8px 0 16px' }}>{tr('Blocked people')}</h1>

        {failed && <LoadFailed onRetry={load} />}
        {!failed && !people && <p style={{ color: 'var(--ink-slate)' }}>{tr('Loading…')}</p>}
        {!failed && people?.length === 0 && (
          <p style={{ ...CARD, padding: '20px', margin: 0, fontSize: '16px', lineHeight: 1.6, color: 'var(--ink-slate)' }}>
            {tr('You haven\'t blocked anyone. If someone ever makes you uncomfortable, open their profile and choose "Block this person". Their requests and messages will disappear for you.')}
          </p>
        )}
        {!failed && people?.length > 0 && (
          <ul style={{ ...CARD, listStyle: 'none', margin: 0 }}>
            {people.map((person, i) => (
              <li key={person.userId} style={{
                display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: '8px 14px', padding: '12px 0',
                borderTop: i === 0 ? 'none' : '1px solid var(--hairline)',
              }}>
                <Avatar name={person.name} size={44} />
                <span style={{ flex: '1 1 120px', minWidth: 0, fontSize: '16px', color: 'var(--ink)', overflowWrap: 'anywhere' }}>
                  {person.name || tr('Someone')}
                </span>
                <button type="button" className="ghost-btn" style={{ minHeight: '44px', marginLeft: 'auto' }} onClick={() => setAsking(person)}
                  aria-label={tr('Unblock {value}', { value: person.name || tr('this person') })}>
                  {tr('Unblock')}
                </button>
              </li>
            ))}
          </ul>
        )}
      </main>
      <ConfirmDialog
        open={!!asking}
        title={tr('Unblock {value}?', { value: asking?.name || tr('this person') })}
        message={tr('Their profile, requests, and messages can appear for you again.')}
        cancelLabel={tr('Keep blocked')}
        confirmLabel={tr('Unblock')}
        loading={busy}
        onConfirm={unblock}
        onCancel={() => setAsking(null)}
      />
    </div>
  );
}
