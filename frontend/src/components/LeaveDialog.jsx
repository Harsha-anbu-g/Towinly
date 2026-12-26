import { useEffect, useState } from 'react';
import { tr } from '../i18n';
import { useLeaveGuard } from '../lib/useLeaveGuard';
import ConfirmDialog from './ConfirmDialog';

/**
 * Asks "Leave without saving?" for the page it sits on. It closes by itself once
 * there is nothing left to lose, for example when a slow save finishes.
 * @param {{isWriting: () => boolean, keptHere?: boolean}} props whether there is something to lose
 * right now, and whether the words stay while only the tab in the address changes
 */
export default function LeaveDialog({ isWriting, keptHere }) {
  const [leave, setLeave] = useState(null);
  useLeaveGuard(isWriting, (go) => setLeave(() => go), keptHere);

  useEffect(() => {
    if (!leave) return undefined;
    const check = setTimeout(() => { if (!isWriting()) setLeave(null); });
    return () => clearTimeout(check);
  });

  return (
    <ConfirmDialog
      open={leave !== null}
      danger
      title={tr('Leave without saving?')}
      message={tr('What you have written here will be lost.')}
      confirmLabel={tr('Leave')}
      cancelLabel={tr('Keep writing')}
      onConfirm={() => { setLeave(null); leave(); }}
      onCancel={() => setLeave(null)}
    />
  );
}
