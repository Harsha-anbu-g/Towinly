// US-004 (Step 3): the elder-side thread section on the elder's connection
// card — the transparency guarantee in UI form. While the friendship is
// shared, it's labeled "Updates your family can see". If the elder turns
// sharing off, family loses the thread but the elder keeps any existing
// notes (locked rule: helper/elder keep seeing it); a truly private
// friendship with no notes shows nothing. The elder's "who in my family
// talks to this helper" lines ride in the same section, so family facts sit
// under one hairline.
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { getLatestFamilyUpdate } from '../api/messages';
import FamilyFold from './FamilyFold';
import FamilyThreadLink from './FamilyThreadLink';
import { tr } from '../i18n';

const TRUST_LEVEL_ORDER = {
  DISCOVERED: 1, MESSAGING: 2, PHONE_CALL: 3, VIDEO_CALL: 4,
  VERIFIED: 5, FIRST_MEET: 6, TRUSTED: 7,
};

const baseGateHolds = (conn) =>
  conn?.status === 'ACTIVE' &&
  (TRUST_LEVEL_ORDER[conn?.currentTrustLevel] ?? 0) >= TRUST_LEVEL_ORDER.FIRST_MEET;

export default function ElderFamilyUpdates({ conn, familyLines = null }) {
  const gate = baseGateHolds(conn);
  const shared = conn?.sharedWithFamily === true;
  // When sharing is off, only keep the thread if notes already exist.
  const [hasNotes, setHasNotes] = useState(false);

  useEffect(() => {
    if (!gate || shared) return undefined;
    let cancelled = false;
    getLatestFamilyUpdate(conn.id)
      .then(res => {
        if (!cancelled) setHasNotes((res.content ?? []).length > 0);
      })
      .catch(() => {});
    return () => { cancelled = true; };
  }, [gate, shared, conn?.id]);

  const sectionStyle = { borderTop: '1px solid var(--hairline)', marginTop: '14px', paddingTop: '14px', display: 'flex', flexDirection: 'column', gap: '10px' };
  if (!gate || (!shared && !hasNotes)) {
    return familyLines ? <div style={sectionStyle}>{familyLines}</div> : null;
  }

  const helperName = conn.otherUserName || tr('your helper');

  return (
    <FamilyFold title={shared ? tr('Updates your family can see') : tr('Updates with {helperName}', { helperName })}>
      <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: 0, lineHeight: 1.5 }}>
        {shared
          ? tr('You, your family and {helperName} all see the same notes.', { helperName })
          : tr("Sharing is off, so your family can't see these notes. You and {helperName} still can.", { helperName })}
        {!shared && <>{' '}<Link to="/family" style={{ color: 'var(--blue-deep)', fontWeight: 600 }}>{tr('Share again on your Family page')}</Link></>}
      </p>
      {familyLines}
      <div>
        <FamilyThreadLink connectionId={conn.id} />
      </div>
    </FamilyFold>
  );
}
