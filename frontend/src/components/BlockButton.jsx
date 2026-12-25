import { useState } from 'react';
import ConfirmDialog from './ConfirmDialog';
import { useToast } from '../context/useToast';
import { blockAndEndFriendship } from '../lib/blockAndEndFriendship';
import { tr } from '../i18n';

/** Asks once, then blocks this person and ends any friendship with them. */
export default function BlockButton({ personId, name, onBlocked, style }) {
  const { toast } = useToast();
  const [asking, setAsking] = useState(false);
  const [busy, setBusy] = useState(false);

  async function block() {
    setBusy(true);
    try {
      const ended = await blockAndEndFriendship(personId);
      if (ended) toast.info(tr("Blocked. You won't see this person anymore."));
      else toast.warn(tr('Blocked. If you two had a friendship, it may come back if you unblock them.'));
      setAsking(false);
      onBlocked();
    } catch {
      toast.error(tr('Could not block right now. Please try again.'));
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <button type="button" className="btn-text" onClick={() => setAsking(true)}
        style={{ color: 'var(--danger-ink)', minHeight: '44px', ...style }}>
        {tr('Block this person')}
      </button>
      <ConfirmDialog
        open={asking}
        danger
        title={tr('Block {who}?', { who: name || tr('this person') })}
        message={tr("You won't see their help requests or messages anymore, and any friendship ends. You can change your mind later in Profile → Blocked people.")}
        confirmLabel={tr('Block')}
        loading={busy}
        onConfirm={block}
        onCancel={() => setAsking(false)}
      />
    </>
  );
}
