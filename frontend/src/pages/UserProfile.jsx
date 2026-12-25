import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useParams, useNavigate } from 'react-router-dom';
import NavBar from '../components/NavBar';
import BlockButton from '../components/BlockButton';
import LoadFailed from '../components/LoadFailed';
import Avatar from '../components/ui/Avatar';
import TrustBadge from '../components/TrustBadge';
import TrustShell from '../components/TrustShell';
import { listBlockedPeople, unblockPerson } from '../api/blocks';
import { getUserProfile } from '../api/messages';
import { listUserReviews } from '../api/profile';
import { listMyConnections, sendConnectionRequest, findLiveConnectionWith, respondToConnection } from '../api/connections';
import { useAuth } from '../context/useAuth';
import { useToast } from '../context/useToast';
import { FROM_PAGE } from '../components/passOnLocks';
import { parseServerDate } from '../lib/utils';
import { tr } from '../i18n';

const CARD = {
  background: 'var(--canvas)', borderRadius: '18px',
  border: '1px solid var(--border)', padding: '24px 28px',
};

const ENTER = (delay) =>
  `fadeSlideUp 0.24s cubic-bezier(0.16, 1, 0.3, 1) ${delay}s both`;

function Chip({ label }) {
  return (
    <span style={{
      fontSize: 'var(--text-xs)', fontWeight: 600,
      background: 'var(--surface-2)', color: 'var(--ink-slate)',
      padding: '4px 11px', borderRadius: '9999px', whiteSpace: 'nowrap',
    }}>
      {label}
    </span>
  );
}

function VerifiedChip({ label }) {
  return (
    <span style={{
      fontSize: 'var(--text-xs)', fontWeight: 600,
      background: 'transparent', color: 'var(--green-deep)',
      border: '1px solid var(--green-line)',
      borderRadius: '9999px', padding: '3px 10px 3px 8px', whiteSpace: 'nowrap',
      display: 'inline-flex', alignItems: 'center', gap: '4px',
    }}>
      <svg aria-hidden width="11" height="11" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round">
        <polyline points="20 6 9 17 4 12" />
      </svg>
      {label}
    </span>
  );
}

function Stars({ rating }) {
  return (
    <span aria-label={tr('{rating} out of 5 stars', { rating })} className="star-lit" style={{ letterSpacing: '-1px', fontSize: '16px' }}>
      {'★'.repeat(rating)}{'☆'.repeat(5 - rating)}
    </span>
  );
}

function Section({ title, delay = 0, children }) {
  return (
    <section style={{ ...CARD, animation: ENTER(delay) }}>
      <h2 style={{ fontSize: 'var(--text-lg)', margin: '0 0 16px' }}>
        {title}
      </h2>
      {children}
    </section>
  );
}

/**
 * The way in to "From Margaret". A slim row rather than a card with a button: it sits above
 * her bio and must not be the loudest thing on somebody's profile.
 */
function PassOnLink({ id, name }) {
  return (
    <Link
      to={`/passed-on/${id}`}
      style={{
        ...CARD, padding: '14px 20px', textDecoration: 'none',
        display: 'flex', alignItems: 'center', gap: '14px', minHeight: '44px',
      }}
    >
      <span aria-hidden style={{
        width: '32px', height: '32px', borderRadius: '50%', background: 'var(--gold-wash)',
        display: 'flex', alignItems: 'center', justifyContent: 'center', flexShrink: 0,
      }}>
        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="var(--gold-deep)"
          strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round">
          <path d="M4 19.5A2.5 2.5 0 0 1 6.5 17H20" />
          <path d="M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2z" />
        </svg>
      </span>
      <span style={{ minWidth: 0 }}>
        <span style={{
          display: 'block', fontSize: 'var(--text-base)', fontWeight: 600,
          color: 'var(--blue-deep)', lineHeight: 1.35,
        }}>
          {FROM_PAGE.linkFromProfile(name)}
        </span>
        <span style={{
          display: 'block', fontSize: 'var(--text-sm)', color: 'var(--ink-slate)',
          lineHeight: 1.4, marginTop: '2px',
        }}>
          {FROM_PAGE.linkBlurb}
        </span>
      </span>
    </Link>
  );
}

/**
 * The profile's one next step: Message a friend, see that a request is
 * waiting, or ask to be friends. Nothing on your own profile, and nothing
 * where family is involved (family members don't make friends here).
 */
function ProfileAction({ id, profileRole }) {
  const { user } = useAuth() || {};
  const [connection, setConnection] = useState(undefined); // undefined = still loading
  const [failed, setFailed] = useState(false);
  const [sending, setSending] = useState(false);
  const [error, setError] = useState('');
  const canAct = !!user && user.userId !== id && user.role !== 'FAMILY' && profileRole !== 'FAMILY';

  const load = useCallback(() => {
    if (!canAct) return;
    listMyConnections()
      .then((list) => { setConnection(findLiveConnectionWith(list, id)); setFailed(false); })
      .catch(() => setFailed(true));
  }, [canAct, id]);

  useEffect(() => { load(); }, [load]);

  if (!canAct) return null;
  if (failed) return <LoadFailed onRetry={load} style={{ marginTop: '20px' }} />;
  if (connection === undefined) return null;

  const ask = async () => {
    setSending(true);
    setError('');
    try {
      setConnection({ ...(await sendConnectionRequest(id)), initiatedByMe: true });
    } catch (err) {
      setError(err?.response?.data?.message || tr('Could not send the request. Please try again.'));
    } finally {
      setSending(false);
    }
  };

  const box = { marginTop: '20px', display: 'flex', flexDirection: 'column', gap: '8px' };
  if (['ACTIVE', 'PAUSED'].includes(connection?.status)) {
    return (
      <div style={box}>
        <Link to={`/messages/${connection.id}`} className="btn-confirm" style={{
          textDecoration: 'none', textAlign: 'center', minHeight: '44px', boxSizing: 'border-box',
        }}>
          {tr('Message')}
        </Link>
      </div>
    );
  }
  const accept = async () => {
    setSending(true);
    setError('');
    try {
      await respondToConnection(connection.id, true);
      setConnection({ ...connection, status: 'ACTIVE' });
    } catch (err) {
      setError(err?.response?.data?.message || tr('Could not respond to request.'));
    } finally {
      setSending(false);
    }
  };

  if (connection?.status === 'PENDING' && connection.initiatedByMe === false) {
    return (
      <div style={box}>
        <button type="button" className="btn-confirm" onClick={accept} disabled={sending} style={{ minHeight: '44px' }}>
          {tr('Accept')}
        </button>
        {error && (
          <p role="alert" style={{ fontSize: 'var(--text-sm)', color: 'var(--red-error)', margin: 0 }}>{error}</p>
        )}
      </div>
    );
  }
  if (connection?.status === 'PENDING') {
    return (
      <p style={{ ...box, fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink-slate)', textAlign: 'center' }}>
        {tr('Requested')}
      </p>
    );
  }
  return (
    <div style={box}>
      <button type="button" className="btn-confirm" onClick={ask} disabled={sending} style={{ minHeight: '44px' }}>
        {sending ? tr('Sending…') : tr('Add Friend')}
      </button>
      {error && (
        <p role="alert" style={{ fontSize: 'var(--text-sm)', color: 'var(--red-error)', margin: 0 }}>{error}</p>
      )}
    </div>
  );
}

function timeAgo(isoString) {
  const secs = Math.floor((Date.now() - parseServerDate(isoString)) / 1000);
  if (secs < 60)   return tr('just now');
  if (secs < 3600) return tr('{n}m ago', { n: Math.floor(secs / 60) });
  if (secs < 86400) return tr('{n}h ago', { n: Math.floor(secs / 3600) });
  const d = Math.floor(secs / 86400);
  if (d < 30)  return tr('{n}d ago', { n: d });
  if (d < 365) return tr('{n}mo ago', { n: Math.floor(d / 30) });
  return tr('{n}y ago', { n: Math.floor(d / 365) });
}

function SkeletonCard({ tall }) {
  const bar = (w, h) => (
    <div style={{ width: w, height: h, borderRadius: '8px', background: 'var(--surface)', animation: 'skeleton-pulse 1.5s ease-in-out infinite' }} />
  );
  return (
    <div style={CARD} aria-hidden>
      <div style={{ display: 'flex', gap: '20px', alignItems: 'center' }}>
        {tall && <div style={{ width: '84px', height: '84px', borderRadius: '50%', background: 'var(--surface)', animation: 'skeleton-pulse 1.5s ease-in-out infinite', flexShrink: 0 }} />}
        <div style={{ display: 'flex', flexDirection: 'column', gap: '10px', flex: 1 }}>
          {bar('45%', '20px')}
          {bar('70%', '14px')}
          {!tall && bar('55%', '14px')}
        </div>
      </div>
    </div>
  );
}

function BlockedCard({ id, name, onUnblocked }) {
  const { toast } = useToast();
  const [busy, setBusy] = useState(false);
  const heading = useRef(null);

  useEffect(() => {
    heading.current?.closest('.app-scroll')?.scrollTo?.({ top: 0, behavior: 'instant' });
    heading.current?.focus({ preventScroll: true });
  }, []);

  async function unblock() {
    setBusy(true);
    try {
      await unblockPerson(id);
      onUnblocked();
    } catch {
      toast.error(tr('Could not unblock right now. Please try again.'));
      setBusy(false);
    }
  }

  return (
    <section style={CARD}>
      <h1 ref={heading} tabIndex={-1} style={{ fontSize: 'var(--text-xl)', lineHeight: 1.3, margin: 0, overflowWrap: 'anywhere', outline: 'none' }}>
        {tr("You've blocked {name}", { name: name || tr('this person') })}
      </h1>
      <p style={{ fontSize: '16px', color: 'var(--ink-slate)', lineHeight: 1.6, margin: '8px 0 16px' }}>
        {tr("You won't see their help requests or messages. If this was a mistake, you can undo it.")}
      </p>
      <button type="button" className="ghost-btn" style={{ minHeight: '44px' }} onClick={unblock} disabled={busy}>
        {tr('Unblock')}
      </button>
    </section>
  );
}

export default function UserProfile() {
  const { id } = useParams();
  const { user } = useAuth() || {};
  const navigate = useNavigate();
  const [profile, setProfile]   = useState(null);
  const [reviews, setReviews]   = useState([]);
  const [loading, setLoading]   = useState(true);
  const [error, setError]       = useState('');
  const [blocked, setBlocked]   = useState(null);

  const load = useCallback(() => {
    Promise.all([
      getUserProfile(id),
      listUserReviews(id),
    ])
      .then(([p, r]) => { setProfile(p); setReviews(r || []); })
      .catch(async () => {
        const person = (await listBlockedPeople().catch(() => [])).find(p => p.userId === id);
        if (person) setBlocked(person);
        else setError(tr('Could not load this profile.'));
      })
      .finally(() => setLoading(false));
  }, [id]);

  useEffect(() => { load(); }, [load]);

  const roleLabel = profile?.role
    ? ({ ELDER: tr('Elder'), HELPER: tr('Helper'), BOTH: tr('Both'), FAMILY: tr('Family') }[profile.role] || profile.role.charAt(0) + profile.role.slice(1).toLowerCase())
    : null;
  const metaLine = profile
    ? [roleLabel, profile.occupation, profile.age ? tr('Age {age}', { age: profile.age }) : null, profile.city]
        .filter(Boolean).join(' · ')
    : '';
  const hasTrust = profile && (profile.trustScore != null || profile.trustTier);
  const isVerified = profile?.verificationStatus === 'VERIFIED';

  const tagGroups = profile ? [
    { label: tr('Can help with'), items: profile.skillsOffered },
    { label: tr('Interests'),     items: profile.interests },
    { label: tr('Hobbies'),       items: profile.hobbies },
    { label: tr('Languages'),     items: profile.languages },
  ].filter(g => g.items?.length > 0) : [];

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)' }}>
      <NavBar />
      <div style={{ maxWidth: '680px', margin: '0 auto', padding: '32px 20px 80px' }}>

        {/* Back */}
        <button
          onClick={() => navigate(-1)}
          style={{
            background: 'none', border: 'none', cursor: 'pointer',
            display: 'flex', alignItems: 'center', gap: '6px',
            fontFamily: 'inherit', fontSize: 'var(--text-sm)', color: 'var(--blue-deep)', fontWeight: 600,
            marginBottom: '16px', padding: 0, minHeight: '44px',
          }}
        >
          <svg aria-hidden width="10" height="16" viewBox="0 0 10 16" fill="none">
            <path d="M8.5 1L1.5 8L8.5 15" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"/>
          </svg>
          {tr('Back')}
        </button>

        {loading && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
            <SkeletonCard tall />
            <SkeletonCard />
          </div>
        )}

        {error && (
          <div role="alert" style={{
            background: 'var(--red-tint)', border: '1px solid var(--red-line)',
            borderRadius: '14px', padding: '16px 20px',
            fontSize: 'var(--text-sm)', color: 'var(--red-error)',
          }}>
            {error}
            <div style={{ marginTop: '12px' }}>
              <button type="button" className="ghost-btn" style={{ minHeight: '44px' }} onClick={() => { setError(''); setLoading(true); load(); }}>{tr('Try again')}</button>
            </div>
          </div>
        )}

        {blocked && (
          <BlockedCard id={id} name={blocked.name} onUnblocked={() => { setBlocked(null); setLoading(true); load(); }} />
        )}

        {profile && !blocked && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>

            {/* Identity */}
            <section style={{ ...CARD, padding: '28px', animation: ENTER(0) }}>
              <div style={{ display: 'flex', gap: '20px', alignItems: 'center' }}>
                <Avatar name={profile.name} photoUrl={profile.photoUrl} size={84} />
                <div style={{ minWidth: 0 }}>
                  <h1 style={{ fontSize: 'var(--text-xl)', lineHeight: 1.2, margin: 0, overflowWrap: 'anywhere' }}>
                    {profile.name || tr('User')}
                  </h1>
                  {profile.username && (
                    <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-4)', margin: '4px 0 0' }}>
                      @{profile.username}
                    </p>
                  )}
                  {metaLine && (
                    <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: '6px 0 0', lineHeight: 1.45 }}>
                      {metaLine}
                    </p>
                  )}
                </div>
              </div>

              {(hasTrust || isVerified || profile.phoneVerified) && (
                <div style={{
                  borderTop: '1px solid var(--hairline)', marginTop: '20px', paddingTop: '16px',
                  display: 'flex', alignItems: 'center', gap: '10px', flexWrap: 'wrap',
                }}>
                  {hasTrust && (
                    <>
                      <span style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', display: 'inline-flex', alignItems: 'center', gap: '6px' }}>
                        <TrustShell size={16} color="var(--trust-gold)" aria-hidden="true" />
                        {profile.trustScore ?? 0}{' '}{profile.trustScore === 1 ? tr('point') : tr('points')}
                      </span>
                      <TrustBadge tier={profile.trustTier} />
                    </>
                  )}
                  {isVerified && <VerifiedChip label={tr('ID verified')} />}
                  {profile.phoneVerified && <VerifiedChip label={tr('Phone verified')} />}
                </div>
              )}

              <ProfileAction id={id} profileRole={profile.role} />
            </section>

            {/* What she passes on. Offered on an elder's profile only — helpers and
                family have no page of their own, so on their profiles this link would
                open something permanently empty. What any one visitor actually finds
                there is the server's decision, not this link's. */}
            {(profile.role === 'ELDER' || profile.role === 'BOTH') && (
              <PassOnLink id={id} name={profile.name || tr('this person')} />
            )}

            {/* Bio */}
            {profile.bio && (
              <Section title={tr('About')} delay={0.05}>
                <p style={{ fontSize: 'var(--text-base)', color: 'var(--ink-soft)', lineHeight: 1.6, margin: 0, maxWidth: '65ch' }}>
                  {profile.bio}
                </p>
              </Section>
            )}

            {/* Skills / Interests / Hobbies / Languages */}
            {tagGroups.length > 0 && (() => {
              const sectionTitle = profile.role === 'HELPER' ? tr('Skills & Interests') : tr('Interests');
              return (
                <Section title={sectionTitle} delay={0.1}>
                  <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
                    {tagGroups.map(group => (
                      <div key={group.label}>
                        {group.label !== sectionTitle && (
                          <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink-slate)', margin: '0 0 8px' }}>
                            {group.label}
                          </p>
                        )}
                        <div style={{ display: 'flex', flexWrap: 'wrap', gap: '6px' }}>
                          {group.items.map(item => <Chip key={item} label={item} />)}
                        </div>
                      </div>
                    ))}
                  </div>
                </Section>
              );
            })()}

            {/* Reviews */}
            <Section title={tr('Reviews') + (reviews.length > 0 ? ` (${reviews.length})` : '')} delay={0.15}>
              {reviews.length === 0 ? (
                <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-4)', margin: 0 }}>
                  {tr('No reviews yet.')}
                </p>
              ) : (
                <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
                  {reviews.map((rv, i) => (
                    <div key={rv.id} style={{
                      paddingBottom: i < reviews.length - 1 ? '16px' : 0,
                      borderBottom: i < reviews.length - 1 ? '1px solid var(--hairline)' : 'none',
                    }}>
                      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '10px', marginBottom: '6px' }}>
                        <div style={{ display: 'flex', alignItems: 'center', gap: '8px', minWidth: 0 }}>
                          <span style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', overflowWrap: 'anywhere' }}>
                            {rv.safetyConcern ? tr('Anonymous') : (rv.reviewerName || tr('Elder'))}
                          </span>
                          {/* Written by a family member for them. Safety reports stay
                              anonymous — the server sends no name for those, so there
                              is simply nothing here to show. */}
                          {rv.actedByName && (
                            <span style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--gold-deep)', overflowWrap: 'anywhere' }}>
                              {tr('written by {actedByName}', { actedByName: rv.actedByName })}
                            </span>
                          )}
                          <Stars rating={rv.rating} />
                        </div>
                        <span style={{ fontSize: 'var(--text-xs)', color: 'var(--ink-4)', flexShrink: 0 }}>
                          {timeAgo(rv.createdAt)}
                        </span>
                      </div>
                      {rv.tags?.length > 0 && (
                        <div style={{ display: 'flex', flexWrap: 'wrap', gap: '4px', marginBottom: '6px' }}>
                          {rv.tags.map(t => <Chip key={t} label={tr(t)} />)}
                        </div>
                      )}
                      {rv.comment && (
                        <p style={{ fontSize: '16px', color: 'var(--ink-mid)', margin: 0, lineHeight: 1.55, maxWidth: '65ch' }}>
                          {rv.comment}
                        </p>
                      )}
                    </div>
                  ))}
                </div>
              )}
            </Section>

            {user && user.userId !== id && (
              <BlockButton personId={id} name={profile.name} onBlocked={() => setBlocked({ name: profile.name })} />
            )}

          </div>
        )}
      </div>
    </div>
  );
}
