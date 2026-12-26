// US-003 (Step 3): the helper-side "Updates for the family" section.
// Rendered on the helper's connection card ONLY while the double gate holds:
// connection ACTIVE + elder shared it with family + trust >= FIRST_MEET.
// Note-led, not chat-led — the composer leads with a post-visit prompt and
// the helper always sees exactly who reads what they write.
import FamilyFold from './FamilyFold';
import FamilyThreadLink from './FamilyThreadLink';
import { tr } from '../i18n';

const TRUST_LEVEL_ORDER = {
  DISCOVERED: 1, MESSAGING: 2, PHONE_CALL: 3, VIDEO_CALL: 4,
  VERIFIED: 5, FIRST_MEET: 6, TRUSTED: 7,
};

const gateHolds = (conn) =>
  conn?.status === 'ACTIVE' &&
  conn?.sharedWithFamily === true &&
  (TRUST_LEVEL_ORDER[conn?.currentTrustLevel] ?? 0) >= TRUST_LEVEL_ORDER.FIRST_MEET;

export default function HelperFamilyUpdates({ conn }) {
  if (!gateHolds(conn)) return null;

  const elderName = conn.otherUserName || 'they';

  return (
    <FamilyFold title={tr('Updates for the family')}>
      <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: 0 }}>
        {tr('Their family and {elderName} can read these notes.', { elderName })}
      </p>
      <div>
        <FamilyThreadLink connectionId={conn.id} label={tr('Write or read family updates')} />
      </div>
    </FamilyFold>
  );
}
