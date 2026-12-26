import { useEffect, useState } from 'react';
import ConfirmDialog from './ConfirmDialog';
import { giveKeyBack, listKeysIHold } from '../api/passon';
import { useToast } from '../context/useToast';
import { KEY_I_HOLD } from './passOnLocks';

export default function KeyIHold({ ownerId, name }) {
  const { toast } = useToast();
  const [keys, setKeys] = useState([]);
  const [asking, setAsking] = useState(false);
  const [sending, setSending] = useState(false);

  useEffect(() => {
    let live = true;
    listKeysIHold()
      .then(rows => { if (live) setKeys(Array.isArray(rows) ? rows : []); })
      .catch(() => {});
    return () => { live = false; };
  }, []);

  const held = keys.find(k => k.ownerId === ownerId);
  if (!held) return null;

  const giveBack = async () => {
    setSending(true);
    try {
      await giveKeyBack(held.id);
      setKeys(rows => rows.filter(k => k.id !== held.id));
      toast.success(KEY_I_HOLD.done(name));
    } catch (err) {
      toast.error(err?.response?.data?.message || KEY_I_HOLD.failed);
    } finally {
      setSending(false);
      setAsking(false);
    }
  };

  return (
    <div style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'space-between', gap: '4px 12px' }}>
      <p style={{ fontSize: '16px', color: 'var(--ink-slate)', lineHeight: 1.5, margin: 0 }}>{KEY_I_HOLD.line(name)}</p>
      <button type="button" className="btn-text" onClick={() => setAsking(true)}>{KEY_I_HOLD.button}</button>
      <ConfirmDialog
        open={asking}
        title={KEY_I_HOLD.title}
        message={KEY_I_HOLD.message(name)}
        confirmLabel={KEY_I_HOLD.confirm}
        cancelLabel={KEY_I_HOLD.cancel}
        danger
        loading={sending}
        onConfirm={giveBack}
        onCancel={() => setAsking(false)}
      />
    </div>
  );
}
