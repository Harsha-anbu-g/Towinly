import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import NavBar from '../components/NavBar';
import PersonLink from '../components/PersonLink';
import BlurFade from '../components/magic/BlurFade';
import {
  listFamilyLinks,
  getFamilyJourney,
  getFamilyStandings,
  openFamilyChat,
  requestFamilyPower,
} from '../api/family';
import { useToast } from '../context/useToast';
import { askBeforeLeaving } from '../lib/leaveQuestion';
import TrustBadge from '../components/TrustBadge';
import TrustJourney from '../components/TrustJourney';
import LoadFailed from '../components/LoadFailed';
import SegmentedTabs from '../components/SegmentedTabs';
import FamilyHelperUpdates from '../components/FamilyHelperUpdates';
import FamilyHelperConnect from '../components/FamilyHelperConnect';
import FamilyNeedsForParent from '../components/FamilyNeedsForParent';
import LeaveDialog from '../components/LeaveDialog';
import FamilyTrustAdvance from '../components/FamilyTrustAdvance';
import FamilyReviewForParent from '../components/FamilyReviewForParent';
import KeyIHold from '../components/KeyIHold';
import { POWERS } from '../components/familyPowers';
import { SHARING_GIVES } from '../components/sharingGives';
import Avatar from '../components/ui/Avatar';
import { tr } from '../i18n';
import Spoken from '../components/Spoken';

const SF = `-apple-system, 'SF Pro Display', system-ui, sans-serif`;
const SFText = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;

const cardStyle = {
  background: 'var(--canvas)',
  borderRadius: '18px',
  border: '1px solid var(--border)',
  padding: '20px 24px',
  marginBottom: '14px',
};

const sectionH = {
  fontSize: 'var(--text-xl)',
  fontWeight: 400,
  color: 'var(--ink)',
  fontFamily: 'var(--font-display)',
  letterSpacing: '-0.02em',
  margin: 0,
};

// One quiet line of context under a tab heading — never more than a sentence.
const tabLead = {
  fontSize: 'var(--text-sm)',
  color: 'var(--ink-3)',
  fontFamily: SFText,
  lineHeight: 1.5,
  margin: '6px 0 14px',
};

const CheckIcon = () => (
  <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor"
    strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <path d="M20 6 9 17l-5-5" />
  </svg>
);

const ClockIcon = () => (
  <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor"
    strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <circle cx="12" cy="12" r="9" />
    <path d="M12 7v5l3 2" />
  </svg>
);

// Check-in chip — the one thing family wants at a glance, so it rides in the
// page header and stays visible whichever tab is open.
const CheckInChip = ({ checkedIn }) => (
  <span style={{
    display: 'inline-flex', alignItems: 'center', gap: '6px',
    fontSize: 'var(--text-sm)', fontWeight: 600,
    color: checkedIn ? 'var(--green-deep)' : 'var(--ink-3)',
    background: checkedIn ? 'transparent' : 'color-mix(in srgb, var(--ink-3) 7%, transparent)',
    border: checkedIn
      ? '1px solid color-mix(in srgb, var(--green-deep) 25%, transparent)'
      : '1px solid var(--border)',
    borderRadius: '16px', padding: '5px 12px',
  }}>
    {checkedIn ? <CheckIcon /> : <ClockIcon />}
    {checkedIn ? tr('Checked in today') : tr('No check-in yet today')}
  </span>
);

/**
 * One parent, in full. The family home page got too crowded once a parent had
 * help requests, friendships, trust ladders and guardian actions all stacked in
 * a single card (user call 2026-07-20), so the list stayed there and the depth
 * moved here.
 *
 * That depth then became one 2,300px scroll of equally loud cards. It is three
 * tabs now, one job each (user call 2026-07-26): the friendships they share,
 * how they are today, and what this family member is allowed to do. Friendships
 * is the landing tab — the trust ladder is what family should see on arrival
 * (user call 2026-07-26) — and the check-in chip sits in the header so the
 * "are they alright?" answer never hides behind a tab.
 */
export default function FamilyParent() {
  const { elderId } = useParams();
  const navigate = useNavigate();
  const { toast } = useToast();
  const [family, setFamily] = useState({ activeLinks: [] });
  const [journey, setJourney] = useState([]);
  const [standings, setStandings] = useState([]);
  const [standingsLoaded, setStandingsLoaded] = useState(false);
  const [loaded, setLoaded] = useState(false);
  const [failed, setFailed] = useState({ links: false, journey: false });
  const [openingChat, setOpeningChat] = useState(false);
  const [askingPower, setAskingPower] = useState(null);
  const [tab, setTab] = useState('friendships');
  const tabsRef = useRef(null);

  // Tabs are different lengths, so switching from the bottom of a long one used
  // to drop you into the middle of the next. 'nearest' only moves the page when
  // the strip has actually scrolled away, and it moves without animation —
  // navigation is not the place for motion.
  const reviewing = useRef(new Set());
  const onWriting = useCallback((is, review) => {
    if (is) reviewing.current.add(review);
    else reviewing.current.delete(review);
  }, []);
  const isReviewing = useCallback(() => reviewing.current.size > 0, []);
  const changeTab = (next) => askBeforeLeaving(() => {
    setTab(next);
    tabsRef.current?.scrollIntoView({ block: 'nearest' });
  });

  const load = useCallback(() => {
    return Promise.all([
      listFamilyLinks()
        .then(r => { setFamily(r); setFailed(f => ({ ...f, links: false })); })
        .catch(() => setFailed(f => ({ ...f, links: true }))),
      getFamilyJourney()
        .then(r => { setJourney(r?.elders || []); setFailed(f => ({ ...f, journey: false })); })
        .catch(() => setFailed(f => ({ ...f, journey: true }))),
      getFamilyStandings()
        .then(r => { setStandings(r?.standings || []); setStandingsLoaded(true); })
        .catch(() => {}),
    ]).finally(() => setLoaded(true));
  }, []);

  useEffect(() => { load(); }, [load]);

  // Open (or reopen) the private chat with the parent. The link is the only
  // permission; the server checks it and hands back the conversation to open.
  const messageParent = async () => {
    if (openingChat) return;
    setOpeningChat(true);
    try {
      const r = await openFamilyChat(elderId);
      navigate(`/messages/${r}`);
    } catch (err) {
      toast.error(err?.response?.data?.message || tr('Could not open the chat. Please try again.'));
      setOpeningChat(false);
    }
  };

  // Only the family side of the link — this page never renders my own elder seat.
  const link = (family.activeLinks || []).find(l => !l.iAmElder && l.elderId === elderId);
  const j = journey.find(e => e.elderId === elderId);
  const powers = link?.delegatedPowers || [];
  // Consent flow: powers I've asked for that are still waiting on their answer.
  const pendingAsks = (link?.pendingPowerRequests || []).map(r => r.power);

  const sharedHelpers = j?.sharedHelpers || [];
  const elderName = j?.elderName || link?.otherUserName || tr('your parent');
  const firstName = elderName.split(' ')[0];
  const openNeedsCount = j?.openNeedsCount || 0;

  const askFor = async (powerKey) => {
    if (!link || askingPower) return;
    setAskingPower(powerKey);
    try {
      await requestFamilyPower(link.id, { power: powerKey });
      toast.success(tr('Asked. {elderName} decides on their My Family page.', { elderName }));
      await load();
    } catch (err) {
      toast.error(err?.response?.data?.message || tr('Could not send the ask. Please try again.'));
    } finally {
      setAskingPower(null);
    }
  };

  const backBtn = (
    <button type="button" className="page-back" onClick={() => askBeforeLeaving(() => navigate('/family-home'))}>{tr('My Parents')}</button>
  );

  if (loaded && !link && failed.links) {
    return (
      <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)', fontFamily: SFText }}>
        <NavBar />
        <div className="page">
          {backBtn}
          <LoadFailed onRetry={load} style={{ marginTop: '16px' }} />
        </div>
      </div>
    );
  }

  if (loaded && !link) {
    return (
      <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)', fontFamily: SFText }}>
        <NavBar />
        <div className="page">
          {backBtn}
          <div className="empty" style={{ ...cardStyle, padding: '40px 24px', textAlign: 'center', marginTop: '16px' }}>
            <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px', fontFamily: SF }}>
              {tr('This parent is no longer linked to you')}
            </p>
            <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: 0 }}>
              {tr('This link may have been removed. Go back to see who you are linked with now.')}
            </p>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)', fontFamily: SFText }}>
      <NavBar />
      <div className="page">
        {backBtn}

        <BlurFade delay={2}>
          {/* Wraps rather than collides: on a phone the Message button drops to
              its own line instead of sitting on top of the check-in chip. */}
          <div style={{ display: 'flex', alignItems: 'flex-start', gap: '14px', flexWrap: 'wrap', marginBottom: '24px' }}>
            <PersonLink userId={elderId} photo><Avatar name={elderName} size={52} /></PersonLink>
            <div style={{ flex: '1 1 200px', minWidth: 0 }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: '10px', flexWrap: 'wrap' }}>
                <h1 className="page-title" style={{ margin: 0 }}><PersonLink userId={elderId}>{elderName}</PersonLink></h1>
                {j && <CheckInChip checkedIn={j.checkedInToday} />}
              </div>
              <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: '2px 0 0' }}>
                {link?.relationship ? tr("You're {elderName}'s {toLowerCase}", { elderName, toLowerCase: link.relationship.toLowerCase() }) : tr('Your family member')}
              </p>
            </div>
            <button
              type="button"
              onClick={() => askBeforeLeaving(messageParent)}
              disabled={openingChat}
              style={{
                display: 'inline-flex', alignItems: 'center', gap: '8px', flexShrink: 0,
                alignSelf: 'center',
                minHeight: '44px', padding: '9px 16px', background: 'var(--blue)', color: '#fff',
                border: 'none', borderRadius: '9999px', cursor: openingChat ? 'default' : 'pointer',
                fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: SFText, opacity: openingChat ? 0.6 : 1,
              }}
            >
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" style={{ flexShrink: 0 }}>
                <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z" />
              </svg>
              {openingChat ? tr('Opening…') : tr('Message {firstName}', { firstName })}
            </button>
          </div>
        </BlurFade>

        {/* Three jobs, three tabs. Only the "today" tab carries a count badge —
            an open help request is the one thing that may want acting on. */}
        <div ref={tabsRef}>
          <SegmentedTabs
            segments={[
              { id: 'friendships', label: tr('Friendships') },
              /* "Today", not "Margaret today" — the name is in the heading right
                 above, and the longer label truncated on a phone. */
              { id: 'today', label: tr('Today'), count: openNeedsCount, notify: openNeedsCount > 0 },
              { id: 'powers', label: tr('What I can do') },
            ]}
            value={tab}
            onChange={changeTab}
            label={tr('Friendships, how they are today, and what you can do')}
          />
        </div>

        {/* ── Friendships they chose to share ──────────────────────────────
            One card each, holding both what you can see and, where the parent
            has trusted you, what you can do in their name. What sharing gives
            you is explained once — in the empty state, and on the What I can
            do tab — never as a standing preamble above the cards. */}
        {tab !== 'powers' && failed.journey && !j && <LoadFailed onRetry={load} style={{ marginTop: '18px' }} />}
        {tab === 'friendships' && j && (
          <BlurFade delay={3}>
            <div role="tabpanel" aria-labelledby="panel-friendships" style={{ marginTop: '18px' }}>
              <LeaveDialog isWriting={isReviewing} />
              <h2 id="panel-friendships" style={{ ...sectionH, fontSize: 'var(--text-lg)' }}>
                {tr('Friendships shared with you')}
              </h2>
              <p style={tabLead}>
                {tr('{elderName} chooses which friendships you see here.', { elderName })}
              </p>

              {sharedHelpers.length === 0 ? (
                <div style={{ ...cardStyle, padding: '28px 24px' }}>
                  <p style={{ fontSize: '16px', color: 'var(--ink)', fontWeight: 600, margin: '0 0 10px', lineHeight: 1.5 }}>
                    {tr('No friendships shared with you yet.')}
                  </p>
                  <p style={{ fontSize: '16px', color: 'var(--ink-3)', margin: '0 0 8px', lineHeight: 1.5 }}>
                    {tr('When {elderName} shares one, you can:', { elderName })}
                  </p>
                  <ul style={{ margin: 0, padding: '0 0 0 20px', listStyleType: 'disc' }}>
                    {SHARING_GIVES.map(g => (
                      <li key={g.key} style={{ fontSize: '16px', color: 'var(--ink-3)', lineHeight: 1.5, marginBottom: '4px' }}>
                        {g.family(elderName)}
                      </li>
                    ))}
                  </ul>
                </div>
              ) : (
                <div className="rows">{sharedHelpers.map(h => {
                  // The doing is folded in beside the seeing. Each control only
                  // shows when the parent granted that power AND the ladder is at
                  // the point it applies — the same gate each component holds on
                  // its own, so the "for them" note never sits above empty space.
                  const canAdvance = powers.includes('ADVANCE_TRUST') && h.currentTrustLevel !== 'TRUSTED';
                  const canReview = powers.includes('LEAVE_REVIEWS') && h.currentTrustLevel === 'TRUSTED' && !!h.helperUserId;
                  const canAct = canAdvance || canReview;
                  return (
                    <div
                      key={h.connectionId}
                      className="wide-card"
                      style={{
                        ...cardStyle,
                        border: h.readyToMeet
                          ? '1px solid color-mix(in srgb, var(--blue-deep) 35%, transparent)'
                          : '1px solid var(--border)',
                        background: h.readyToMeet
                          ? 'color-mix(in srgb, var(--blue) 6%, transparent)'
                          : 'var(--canvas)',
                      }}
                    >
                      <div className="wide-in">
                      <div className="wide-a">
                      {/* Identity is one target: avatar, name and chevron
                          all open the profile, instead of a name link plus a
                          second "see their full profile" line saying the same. */}
                      <button
                        type="button"
                        onClick={() => askBeforeLeaving(() => navigate(`/user/${h.helperUserId}`))}
                        style={{
                          display: 'flex', alignItems: 'center', gap: '12px', width: '100%',
                          background: 'none', border: 'none', padding: 0, margin: 0,
                          cursor: 'pointer', textAlign: 'left', fontFamily: 'inherit',
                        }}
                      >
                        <Spoken words={tr("View {helperName}'s profile", { helperName: h.helperName })}>
                          <Avatar name={h.helperName} photoUrl={h.helperPhotoUrl} size={44} />
                          <span style={{
                            flex: 1, minWidth: 0, display: 'flex', alignItems: 'center',
                            gap: '8px', flexWrap: 'wrap',
                          }}>
                            <span style={{
                              fontSize: 'var(--text-base)', fontWeight: 600, color: 'var(--blue-deep)',
                              fontFamily: SF, textDecoration: 'underline', textUnderlineOffset: '2px',
                            }}>
                              {h.helperName}
                            </span>
                          </span>
                          <svg width="9" height="15" viewBox="0 0 10 16" fill="none" aria-hidden="true"
                            style={{ flexShrink: 0, color: 'var(--ink-4)' }}>
                            <path d="M1.5 1L8.5 8L1.5 15" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
                          </svg>
                        </Spoken>
                      </button>
                      <Link to={`/trust/${h.helperUserId}`} className="trust-link">
                        <TrustBadge tier={h.tier} score={h.trustScore} />
                        <span className="sr-only">{tr('See how it was earned')}</span>
                      </Link>

                      <TrustJourney
                        currentTrustLevel={h.currentTrustLevel}
                        otherUserName={h.helperName}
                        readOnly
                      />

                      {h.readyToMeet && (
                        <p style={{
                          display: 'flex', alignItems: 'center', gap: '6px',
                          fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--blue-deep)',
                          margin: '10px 0 0', lineHeight: 1.4,
                        }}>
                          <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                            strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" style={{ flexShrink: 0 }}>
                            <path d="M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2" />
                            <circle cx="12" cy="7" r="4" />
                          </svg>
                          {tr('{helperName} is getting ready to meet in person', { helperName: h.helperName })}
                        </p>
                      )}

                      </div>
                      <div className="wide-b">
                      <FamilyHelperConnect
                        helper={h}
                        standing={standings.find(s => s.standingConnectionId === h.connectionId)}
                        standingsLoaded={standingsLoaded}
                        stillOpen={standings.some(s => !s.paused && s.helperUserId === h.helperUserId)}
                        elderName={elderName}
                        onChanged={load}
                      />

                      <FamilyHelperUpdates helper={h} elderName={elderName} />

                      {/* Act for me — only what the parent has actually trusted
                          you with, right beside the friendship it acts on. */}
                      {canAct && (
                        <div style={{ marginTop: '16px', borderTop: '1px solid var(--border)', paddingTop: '14px' }}>
                          <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--gold-deep)', fontFamily: SFText, margin: '0 0 8px', lineHeight: 1.5 }}>
                            {tr('Acting for {firstName}', { firstName })}
                          </p>
                          {canAdvance && (
                            <FamilyTrustAdvance
                              connectionId={h.connectionId}
                              helperName={h.helperName}
                              elderName={elderName}
                              currentTrustLevel={h.currentTrustLevel}
                              waitingForHelper={h.waitingForHelper}
                              onChanged={load}
                            />
                          )}
                          {canReview && (
                            <FamilyReviewForParent
                              helper={h}
                              elderId={j.elderId}
                              elderName={elderName}
                              onWriting={onWriting}
                            />
                          )}
                        </div>
                      )}
                      </div>
                      </div>
                    </div>
                  );
                })}</div>
              )}
            </div>
          </BlurFade>
        )}

        {/* ── How they are today: the check-in, and the help they've asked for ── */}
        {tab === 'today' && j && (
          <BlurFade delay={3}>
            <div role="tabpanel" aria-labelledby="panel-today" style={{ marginTop: '18px' }}>
              <h2 id="panel-today" style={{ ...sectionH, fontSize: 'var(--text-lg)' }}>{tr('How {elderName} is today', { elderName })}</h2>
              <p style={tabLead}>
                {j.checkedInToday
                  ? tr('{elderName} has checked in today.', { elderName })
                  : tr('{elderName} has not checked in yet today.', { elderName })}
              </p>

              <div style={{ ...cardStyle, paddingTop: '4px' }}>
                {/* Seeing their open requests was never a power; acting on them
                    is. Both live here — the list reads only unless the parent
                    granted MANAGE_HELP_REQUESTS, and the server re-checks that
                    grant before any change goes through. */}
                <FamilyNeedsForParent
                  elderId={j.elderId}
                  elderName={elderName}
                  openNeeds={j.openNeeds}
                  canManage={powers.includes('MANAGE_HELP_REQUESTS')}
                  onChanged={load}
                />
              </div>
            </div>
          </BlurFade>
        )}

        {/* ── What I can do — consent flow. Each power is on, waiting, or
            askable. Asking never grants anything; it puts a plain yes/no card
            in front of the parent, in the same words their Controls switches
            use. This tab is also where sharing is explained, once. */}
        {tab === 'powers' && link && (
          <BlurFade delay={3}>
            <div role="tabpanel" aria-labelledby="panel-powers" style={{ marginTop: '18px' }}>
              <h2 id="panel-powers" style={{ ...sectionH, fontSize: 'var(--text-lg)' }}>
                {tr('What I can do for {elderName}', { elderName })}
              </h2>
              <p style={tabLead}>
                {tr('{elderName} decides each of these. Anything you do is done for {firstName}, with your name on it.', { elderName, firstName })}
              </p>

              <div className="cols">
              <div style={cardStyle}>
                {POWERS.map(p => {
                  const isGranted = powers.includes(p.key);
                  const isWaiting = pendingAsks.includes(p.key);
                  return (
                    <div key={p.key} style={{
                      display: 'flex', alignItems: 'center', justifyContent: 'space-between',
                      gap: '12px', padding: '12px 0', borderBottom: '1px solid var(--hairline)',
                    }}>
                      <div style={{ minWidth: 0 }}>
                        <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)', fontFamily: SFText, margin: 0 }}>
                          {p.title}
                        </p>
                        <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: '2px 0 0', lineHeight: 1.45 }}>
                          {isGranted
                            ? tr('{elderName} lets you do this.', { elderName })
                            : isWaiting
                              ? tr('You asked. Waiting for {elderName} to decide. They answer on their My Family page.', { elderName })
                              : p.key === 'LEAVE_REVIEWS'
                                ? tr('Not on yet. You can ask {elderName}. Reviews unlock when a friendship is fully trusted.', { elderName })
                                : tr('Not on yet. You can ask {elderName}.', { elderName })}
                        </p>
                      </div>
                      {isGranted ? (
                        <span style={{
                          display: 'inline-flex', alignItems: 'center', gap: '6px', flexShrink: 0,
                          fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--green-deep)',
                          background: 'transparent',
                          border: '1px solid color-mix(in srgb, var(--green-deep) 25%, transparent)',
                          borderRadius: '9999px', padding: '5px 12px', whiteSpace: 'nowrap',
                        }}>
                          <CheckIcon />
                          {tr('On')}
                        </span>
                      ) : isWaiting ? (
                        <span style={{
                          flexShrink: 0, fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink-3)',
                          background: 'var(--chip-neutral)', border: '1px solid var(--border)',
                          borderRadius: '9999px', padding: '5px 12px', whiteSpace: 'nowrap',
                        }}>
                          {tr('Waiting')}
                        </span>
                      ) : (
                        <button
                          type="button"
                          onClick={() => askFor(p.key)}
                          disabled={askingPower !== null}
                          style={{
                            flexShrink: 0, minHeight: '44px', padding: '9px 16px',
                            background: 'none', color: 'var(--blue-deep)',
                            border: '1px solid var(--blue-soft)', borderRadius: '9999px',
                            fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: SFText,
                            cursor: askingPower ? 'wait' : 'pointer', whiteSpace: 'nowrap',
                          }}
                        >
                          <Spoken words={`${tr('Ask {firstName}', { firstName })}, ${p.title}`}>
                            {askingPower === p.key ? tr('Asking…') : tr('Ask {firstName}', { firstName })}
                          </Spoken>
                        </button>
                      )}
                    </div>
                  );
                })}
              </div>

              {/* The one home for what sharing gives you — it used to sit above
                  every friendship card, on every visit. */}
              <div style={cardStyle}>
                <h3 style={{ ...sectionH, fontSize: '16px', marginBottom: '8px' }}>
                  {tr('On a friendship {elderName} shares, you can:', { elderName })}
                </h3>
                <ul style={{ margin: 0, padding: '0 0 0 20px', listStyleType: 'disc' }}>
                  {SHARING_GIVES.map(g => (
                    <li key={g.key} style={{ fontSize: '16px', color: 'var(--ink-3)', lineHeight: 1.5, marginBottom: '4px' }}>
                      {g.family(elderName)}
                    </li>
                  ))}
                </ul>
              </div>

              <KeyIHold ownerId={elderId} name={elderName} />
              </div>
            </div>
          </BlurFade>
        )}

      </div>
    </div>
  );
}
