import { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { Users, UserPlus, Newspaper } from 'lucide-react';
import { useAuth } from '../context/useAuth';
import { useWide } from '../lib/useWide';
import NavBar from '../components/NavBar';
import PersonLink from '../components/PersonLink';
import BlurFade from '../components/magic/BlurFade';
import {
  listFamilyLinks,
  getFamilyAlerts,
  getFamilyJourney,
  requestFamilyLink,
  respondToFamilyInvite,
  removeFamilyLink,
} from '../api/family';
import { useToast } from '../context/useToast';
import ListSearch, { SearchMiss } from '../components/ListSearch';
import { filterByQuery } from '../lib/searchFilter';
import LoadFailed from '../components/LoadFailed';
import { pollVisible } from '../lib/pollVisible';
import SmoothInput from '../components/SmoothInput';
import KeyholderAsk from '../components/KeyholderAsk';
import Avatar from '../components/ui/Avatar';
import { useOpenTabInView } from '../lib/useOpenTabInView';
import { parseServerDate } from '../lib/utils';
import { dateLocale, tr } from '../i18n';
import emphasize from '../i18n/emphasize';
import Spoken from '../components/Spoken';
// The per-parent detail — trust ladders, guardian actions, the updates thread —
// now lives on FamilyParent.jsx, so this page imports none of it.

const SF = `-apple-system, 'SF Pro Display', system-ui, sans-serif`;
const SFText = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;

// The pill names the kind of news; the server's sentence carries the details.
// No second line restating that sentence: it read as the same paragraph twice
// (UI/UX audit 2026-11-17).
// Alert kinds whose sentence the server always starts with the parent's name
// (backend PassOnAlertService).
const NAME_FIRST_KINDS = new Set(['KEYHOLDER_ASKED', 'SEALED_BOX_SET', 'SEALED_BOX_OPENED']);

const ALERT_KINDS = {
  SOS: {
    get label() { return tr('Urgent help'); },
    color: 'var(--red-deep)',
  },
  INACTIVITY: {
    get label() { return tr('Quiet lately'); },
    color: 'var(--gold-deep)',
  },
  FIRST_MEET: {
    get label() { return tr('First meeting'); },
    color: 'var(--blue-deep)',
  },
};

const cardStyle = {
  background: 'var(--canvas)',
  borderRadius: '18px',
  border: '1px solid var(--border)',
  padding: '20px 24px',
  marginBottom: '14px',
};

const ghostBtn = {
  background: 'transparent',
  color: 'var(--ink-3)',
  border: '1.5px solid var(--border)',
  borderRadius: '9999px',
  padding: '10px 18px',
  minHeight: '44px',
  fontSize: 'var(--text-sm)',
  fontWeight: 600,
  fontFamily: SFText,
  cursor: 'pointer',
};

const fillBtn = {
  background: 'var(--action-fill)',
  color: 'var(--action-ink)',
  border: 'none',
  borderRadius: '9999px',
  padding: '10px 20px',
  minHeight: '44px',
  fontSize: 'var(--text-sm)',
  fontWeight: 600,
  fontFamily: SFText,
  cursor: 'pointer',
};

const sectionH = {
  fontSize: 'var(--text-xl)',
  fontWeight: 400,
  color: 'var(--ink)',
  fontFamily: 'var(--font-display)',
  letterSpacing: '-0.02em',
  margin: 0,
};

/* Reassurance: the one-line answer to "is Mum okay" that this page leads with.
   Priority: an urgent alert beats quiet, quiet beats the check-in chip. "Quiet"
   comes from the check-in date itself, NOT the INACTIVITY alert — that alert
   lingers for days after a parent starts checking in again, and a stale "quiet"
   band beside a green "checked in today" chip would read as a broken page. */
const QUIET_AFTER_DAYS = 5; // matches the server's inactivity threshold
const REFRESH_MS = 30000;

function reassuranceFor(elderName, j, alerts, elderId, stale) {
  const now = Date.now();
  const sos = (alerts || []).some(a =>
    a.type === 'SOS' && a.elderId === elderId &&
    now - (parseServerDate(a.createdAt)?.getTime() ?? 0) < 48 * 3600 * 1000);
  if (sos) {
    return { kind: 'urgent', color: 'var(--red-deep)', text: tr('{elderName} asked for urgent help. See News.', { elderName }) };
  }
  if (j?.lastCheckinDate) {
    const days = Math.floor((now - new Date(j.lastCheckinDate).getTime()) / 86400000);
    if (days >= QUIET_AFTER_DAYS) {
      return { kind: 'quiet', color: 'var(--gold-deep)', text: tr("It's been quiet. {elderName} hasn't checked in for a few days.", { elderName }) };
    }
  }
  if (stale) {
    return { kind: 'unknown', color: 'var(--ink-3)', text: tr("We couldn't check on {elderName} right now.", { elderName }) };
  }
  if (j?.checkedInToday) {
    return { kind: 'well', color: 'var(--green-deep)', text: tr('All looks well. {elderName} checked in today.', { elderName }) };
  }
  return { kind: 'none', color: 'var(--ink-3)', text: tr('No check-in yet today.') };
}

function friendlyDate(iso) {
  if (!iso) return '';
  const d = parseServerDate(iso);
  if (!d) return '';
  return tr('{date} at {time}', {
    date: d.toLocaleDateString(dateLocale(), { month: 'long', day: 'numeric' }),
    time: d.toLocaleTimeString(dateLocale(), { hour: 'numeric', minute: '2-digit' }),
  });
}

export default function FamilyHome() {
  const { toast } = useToast();
  const navigate = useNavigate();
  const [family, setFamily] = useState({ activeLinks: [], incomingRequests: [], outgoingRequests: [] });
  const [alerts, setAlerts] = useState([]);
  const [journey, setJourney] = useState([]);
  // Same section-tab pattern as the elder/helper dashboards (user call 2026-07-19).
  const { user } = useAuth();
  const wide = useWide();
  const [searchParams] = useSearchParams();
  const [tab, setTab] = useState(['add', 'news'].includes(searchParams.get('tab')) ? searchParams.get('tab') : 'parents');
  const tabRow = useOpenTabInView(tab);
  const [loaded, setLoaded] = useState(false);
  const [form, setForm] = useState({ identifier: '', relationship: '' });
  const [sending, setSending] = useState(false);
  const [formMsg, setFormMsg] = useState('');
  const [busyId, setBusyId] = useState(null);
  const [query, setQuery] = useState('');

  // Guardian powers and trust standings are only ever acted on from a parent's
  // own page, so this list no longer fetches them.
  const [failed, setFailed] = useState({ links: false, alerts: false, journey: false });
  const newestLoad = useRef(0);
  const load = useCallback(async (signal) => {
    const turn = ++newestLoad.current;
    const [links, news, progress] = await Promise.allSettled([
      listFamilyLinks(), getFamilyAlerts(), getFamilyJourney(),
    ]);
    if (signal?.aborted || turn !== newestLoad.current) return;
    if (links.value) setFamily(links.value);
    if (news.value) setAlerts(news.value.alerts || []);
    if (progress.value) setJourney(progress.value.elders || []);
    setFailed({
      links: links.status === 'rejected',
      alerts: news.status === 'rejected',
      journey: progress.status === 'rejected',
    });
    setLoaded(true);
  }, []);

  useEffect(() => pollVisible(load, REFRESH_MS), [load]);

  // This screen is the FAMILY seat: only show links where I'm the family side.
  const familySide = (list) => (list || []).filter(l => !l.iAmElder);
  const linked = familySide(family.activeLinks);
  const everyone = [...linked, ...familySide(family.incomingRequests), ...familySide(family.outgoingRequests)];
  const matching = (list) => filterByQuery(familySide(list), query, l => [l.otherUserName]);
  const elders = matching(family.activeLinks);
  const incoming = matching(family.incomingRequests);
  const outgoing = matching(family.outgoingRequests);
  const nothingFound = everyone.length > 0 && elders.length + incoming.length + outgoing.length === 0;

  async function sendRequest(e) {
    e.preventDefault();
    setSending(true); setFormMsg('');
    try {
      await requestFamilyLink({
        identifier: form.identifier.trim(),
        relationship: form.relationship.trim(),
        side: 'elder',
      });
      setForm({ identifier: '', relationship: '' });
      setTab('parents');
      toast.success(tr('Request sent. You become family here once they accept.'));
      await load();
    } catch (err) {
      setFormMsg(err?.response?.data?.message || tr('Could not send the request. Please try again.'));
    } finally { setSending(false); }
  }

  async function respond(id, accept) {
    setBusyId(id);
    try {
      await respondToFamilyInvite(id, { accept });
      toast.success(accept ? tr("You're now linked as their family.") : tr('Request declined.'));
      await load();
    } catch (err) {
      toast.error(err?.response?.data?.message || tr('Something went wrong. Please try again.'));
    } finally { setBusyId(null); }
  }

  async function cancelRequest(id) {
    setBusyId(id);
    try {
      await removeFamilyLink(id);
      toast.success(tr('Request cancelled.'));
      await load();
    } catch (err) {
      toast.error(err?.response?.data?.message || tr('Could not cancel the request. Please try again.'));
    } finally { setBusyId(null); }
  }

  const f = (key) => ({ value: form[key], onChange: e => setForm(p => ({ ...p, [key]: e.target.value })) });

  const moveTab = (e) => {
    const all = [...e.currentTarget.parentElement.children];
    const i = all.indexOf(e.currentTarget);
    const next = {
      ArrowRight: all[i + 1] ?? all[0], ArrowDown: all[i + 1] ?? all[0],
      ArrowLeft: all.at(i - 1), ArrowUp: all.at(i - 1),
      Home: all[0], End: all.at(-1),
    }[e.key];
    if (!next) return;
    e.preventDefault();
    next.click();
    next.focus();
  };

  const tabBar = (
    <div className="dash-tab-wrap">
      <div ref={tabRow} className="dash-tab-scroll" role="tablist" aria-orientation={wide && user?.role === 'FAMILY' ? 'vertical' : undefined} aria-label={tr('Family sections')}>
        {[['parents', tr('My Parents'), 0, Users], ['add', tr('Add Parent'), 0, UserPlus], ['news', tr('News'), alerts.length, Newspaper]].map(([id, label, badge, Icon]) => {
          const active = tab === id;
          return (
            <button
              key={id}
              role="tab"
              aria-selected={active}
              tabIndex={active ? 0 : -1}
              onClick={() => setTab(id)}
              onKeyDown={moveTab}
            >
              {wide && user?.role === 'FAMILY' && <Icon size={20} strokeWidth={2} aria-hidden="true" />}
              {label}
              {badge > 0 && (
                <span className="dash-tab-badge" style={{
                  background: 'var(--badge-red)', color: 'var(--canvas)',
                }}>{badge}</span>
              )}
            </button>
          );
        })}
      </div>
    </div>
  );

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)', fontFamily: SFText }}>
      <NavBar tabs={tabBar} />

      <main className="dash-content">

        {tab === 'parents' && (<>
        <BlurFade delay={2}>
          <h1 className="sr-only dash-title">{tr('My Parents')}</h1>
        </BlurFade>

        {/* Someone has asked me to hold a key to their Sealed box. Sits with the other
            "they are asking you something" cards, above the parent list, and renders
            nothing at all when nobody has asked. */}
        <KeyholderAsk />

        {everyone.length > 0 && (
          <div style={{ marginBottom: '16px' }}>
            <ListSearch value={query} onChange={setQuery} />
            {nothingFound && <SearchMiss query={query} />}
          </div>
        )}

        {/* Incoming requests — an elder invited me */}
        {incoming.length > 0 && (
          <BlurFade delay={3}>
            <div style={{ margin: '8px 0 16px' }}>
              <h2 style={{ ...sectionH, fontSize: 'var(--text-lg)', marginBottom: '12px' }}>{tr('They added you as family')}</h2>
              <div className="rows">
              {incoming.map(r => (
                <div key={r.id} className="req" style={cardStyle}>
                  <div className="req-who" style={{ display: 'flex', alignItems: 'center', gap: '14px' }}>
                    <PersonLink userId={r.otherUserId} photo><Avatar name={r.otherUserName} size={48} /></PersonLink>
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <p style={{ fontSize: 'var(--text-base)', fontWeight: 600, color: 'var(--ink)', fontFamily: SF, margin: 0 }}><PersonLink userId={r.otherUserId}>{r.otherUserName}</PersonLink></p>
                      <p style={{ fontSize: '16px', color: 'var(--ink-3)', margin: '2px 0 0', lineHeight: 1.5 }}>
                        {r.relationship
                          ? tr("wants you as their family here (as their {relationship}). It's your choice.", { relationship: r.relationship.toLowerCase() })
                          : tr("wants you as their family here. It's your choice.")}
                      </p>
                    </div>
                  </div>
                  <div className="btn-row" style={{ display: 'flex', gap: '10px', marginTop: '14px' }}>
                    <button
                      onClick={() => respond(r.id, true)}
                      disabled={busyId === r.id}
                      style={{ ...ghostBtn, flex: 1, color: 'var(--blue-deep)', borderColor: 'var(--blue-soft)' }}
                    >
                      <Spoken words={tr('Accept {name}', { name: r.otherUserName })}>
                        {tr('Accept')}
                      </Spoken>
                    </button>
                    <button onClick={() => respond(r.id, false)} disabled={busyId === r.id} style={{ ...ghostBtn, flex: 1 }}>
                      <Spoken words={tr('Not now, {name}', { name: r.otherUserName })}>
                        {tr('Not now')}
                      </Spoken>
                    </button>
                  </div>
                </div>
              ))}
              </div>
            </div>
          </BlurFade>
        )}

        {/* Outgoing requests — waiting on the parent */}
        {outgoing.length > 0 && (
          <BlurFade delay={3}>
            <div style={{ margin: '8px 0 16px' }}>
              <h2 style={{ ...sectionH, fontSize: 'var(--text-lg)', marginBottom: '12px' }}>{tr('Requests you sent')}</h2>
              <div className="rows">
              {outgoing.map(r => (
                <div key={r.id} className="req" style={cardStyle}>
                  <div className="req-who" style={{ display: 'flex', alignItems: 'center', gap: '14px' }}>
                    <PersonLink userId={r.otherUserId} photo><Avatar name={r.otherUserName} size={48} /></PersonLink>
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <p style={{ fontSize: 'var(--text-base)', fontWeight: 600, color: 'var(--ink)', fontFamily: SF, margin: 0 }}><PersonLink userId={r.otherUserId}>{r.otherUserName}</PersonLink></p>
                      <p style={{ fontSize: '16px', color: 'var(--ink-3)', margin: '4px 0 0', lineHeight: 1.5 }}>
                        {tr('Waiting for {otherUserName} to accept. Only they can say yes. You can cancel any time.', { otherUserName: r.otherUserName })}
                      </p>
                    </div>
                  </div>
                  <div className="btn-row" style={{ marginTop: '14px' }}>
                    <button onClick={() => cancelRequest(r.id)} disabled={busyId === r.id} style={{ ...ghostBtn, width: '100%' }}>
                      {tr('Cancel request')}
                    </button>
                  </div>
                </div>
              ))}
              </div>
            </div>
          </BlurFade>
        )}

        {/* Linked elder cards */}
        <BlurFade delay={4}>
          <div>
            {loaded && failed.links && linked.length === 0 && <LoadFailed onRetry={() => load()} />}
            {loaded && !failed.links && linked.length === 0 && (
              <div className="empty" style={{ ...cardStyle, padding: '40px 24px', textAlign: 'center' }}>
                <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px', fontFamily: SF }}>
                  {tr('No parent linked yet')}
                </p>
                <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: 0 }}>
                  {emphasize(tr("Use the *Add Parent* tab. They must accept before you're linked."), (part) => <strong>{part}</strong>)}
                </p>
              </div>
            )}

            <div className="rows">
            {elders.map(l => {
              const j = journey.find(e => e.elderId === l.elderId);
              const sharedCount = (j?.sharedHelpers || []).length;
              const band = reassuranceFor(l.otherUserName, j, alerts, l.elderId, failed.alerts || failed.journey);
              return (
                <div key={l.id} className="wide-card" style={cardStyle}>
                  <div className="wide-in">
                  <div className="wide-a">
                  {/* "Is Mum okay" — the band the whole page leads with. */}
                  <div style={{
                    margin: '0 0 14px', padding: '10px 14px', borderRadius: '12px',
                    background: band.kind === 'well'
                      ? 'transparent'
                      : `color-mix(in srgb, ${band.color} 7%, transparent)`,
                    border: band.kind === 'well'
                      ? '1px solid var(--green-line)'
                      : `1px solid color-mix(in srgb, ${band.color} 30%, transparent)`,
                  }}>
                    <p style={{ fontSize: '16px', fontWeight: 600, color: band.color, margin: 0, lineHeight: 1.4, fontFamily: SF }}>
                      {band.text}
                    </p>
                  </div>
                  <div style={{ display: 'flex', alignItems: 'center', flexWrap: 'wrap', gap: '14px' }}>
                    <PersonLink userId={l.otherUserId} photo><Avatar name={l.otherUserName} size={52} /></PersonLink>
                    <div style={{ flex: '1 1 130px', minWidth: 0 }}>
                      <p style={{ fontSize: 'var(--text-base)', fontWeight: 600, color: 'var(--ink)', fontFamily: SF, margin: 0 }}>
                        <PersonLink userId={l.otherUserId}>{l.otherUserName}</PersonLink>
                      </p>
                      <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: '2px 0 0' }}>
                        {l.relationship ? tr("You're their {toLowerCase}", { toLowerCase: l.relationship.toLowerCase() }) : tr('Your family member')}
                      </p>
                    </div>
                    <span style={{
                      fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--green-deep)',
                      background: 'transparent',
                      border: '1px solid color-mix(in srgb, var(--green-deep) 25%, transparent)',
                      borderRadius: '9999px', padding: '6px 14px', whiteSpace: 'nowrap', flexShrink: 0,
                    }}>
                      {tr('Linked')}
                    </span>
                  </div>
                  </div>
                  <div className="wide-b">

                  {/* US-002: parent status line — check-in chip + open help requests */}
                  {j && (
                    <div style={{ display: 'flex', alignItems: 'center', gap: '10px', flexWrap: 'wrap', marginTop: '14px' }}>
                      <span style={{
                        display: 'inline-flex', alignItems: 'center', gap: '6px',
                        fontSize: 'var(--text-sm)', fontWeight: 600,
                        color: j.checkedInToday ? 'var(--green-deep)' : 'var(--ink-3)',
                        background: j.checkedInToday
                          ? 'transparent'
                          : 'color-mix(in srgb, var(--ink-3) 7%, transparent)',
                        border: j.checkedInToday
                          ? '1px solid color-mix(in srgb, var(--green-deep) 25%, transparent)'
                          : '1px solid var(--border)',
                        borderRadius: '9999px', padding: '5px 12px',
                      }}>
                        {j.checkedInToday ? (
                          <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                            strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                            <path d="M20 6 9 17l-5-5" />
                          </svg>
                        ) : (
                          <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                            strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                            <circle cx="12" cy="12" r="9" />
                            <path d="M12 7v5l3 2" />
                          </svg>
                        )}
                        {j.checkedInToday ? tr('Checked in today') : tr('No check-in yet today')}
                      </span>
                      {j.openNeedsCount > 0 && (
                        <span style={{ fontSize: 'var(--text-sm)', fontWeight: 500, color: 'var(--ink-3)' }}>
                          {j.openNeedsCount === 1 ? tr('1 help request open') : tr('{count} help requests open', { count: j.openNeedsCount })}
                        </span>
                      )}
                    </div>
                  )}

                  {/* Everything deeper — their help requests, the friendships they
                      shared, the trust ladders and anything you may do for them —
                      moved to this parent's own page (user call 2026-07-20). The
                      list stays skimmable no matter how much is going on. */}
                  <button
                    type="button"
                    className="open-page"
                    onClick={() => navigate(`/family-home/parent/${l.elderId}`)}
                    style={{
                      display: 'flex', width: '100%', alignItems: 'center', justifyContent: 'space-between',
                      gap: '10px', minHeight: '44px', marginTop: '14px', padding: '10px 16px',
                      background: 'var(--action-fill)', color: 'var(--action-ink)', border: 'none',
                      borderRadius: '9999px', cursor: 'pointer',
                      fontSize: '16px', fontWeight: 600, fontFamily: SFText,
                    }}
                  >
                    <span>
                      {tr("Open {otherUserName}'s page", { otherUserName: l.otherUserName })}
                      {sharedCount > 0 && ' · ' + (sharedCount === 1 ? tr('1 friendship') : tr('{count} friendships', { count: sharedCount }))}
                    </span>
                    <svg width="9" height="15" viewBox="0 0 10 16" fill="none" aria-hidden="true" style={{ flexShrink: 0 }}>
                      <path d="M1.5 1L8.5 8L1.5 15" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
                    </svg>
                  </button>
                  </div>
                  </div>

                </div>
              );
            })}
            </div>
          </div>
        </BlurFade>

        {/* Alert feed */}
        </>)}

        {tab === 'add' && (
        <BlurFade delay={2}>
          <h1 className="sr-only dash-title">{tr('Add your parent')}</h1>
          <div style={cardStyle}>
            <p style={{ fontSize: '16px', color: 'var(--ink-3)', marginBottom: '18px', lineHeight: 1.5 }}>
              {tr('Type their exact Towinly username, email or phone. They must say yes before you see anything.')}
            </p>
            <form onSubmit={sendRequest} style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
              <div className="fields">
              <div>
                <label htmlFor="parent-identifier" style={{ display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>
                  {tr('Username, email or phone')}
                </label>
                <SmoothInput id="parent-identifier" {...f('identifier')} className="field" placeholder={tr('Exactly as they use it on Towinly')} required />
              </div>
              <div>
                <label htmlFor="parent-relationship" style={{ display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>
                  {tr('Relationship (what you are to them)')}
                </label>
                <SmoothInput id="parent-relationship" {...f('relationship')} className="field" placeholder={tr('Daughter, Son, Niece…')} />
              </div>
              </div>
              {formMsg && (
                <p role="alert" className="danger-text" style={{ fontSize: 'var(--text-sm)', fontWeight: 500, margin: 0 }}>{formMsg}</p>
              )}
              <div className="btn-row" style={{ display: 'flex', gap: '10px', flexWrap: 'wrap' }}>
                <button type="submit" disabled={sending} style={{ ...fillBtn, flex: 1, fontSize: '16px' }}>
                  {sending ? tr('Sending…') : tr('Send request')}
                </button>
                <button type="button" onClick={() => { setTab('parents'); setFormMsg(''); }} style={{ ...ghostBtn, flex: 1, fontSize: '16px' }}>
                  {tr('Back to my parents')}
                </button>
              </div>
            </form>
          </div>
        </BlurFade>
        )}

        {tab === 'news' && (
        <BlurFade delay={5}>
          <div>
            <h1 className="sr-only dash-title">{tr('News about your family')}</h1>
            <p className="page-lead">
              {tr('Alerts appear here when something needs your attention. Nothing is sent by text or email.')}
            </p>

            {loaded && failed.alerts && <LoadFailed onRetry={() => load()} />}
            {loaded && !failed.alerts && alerts.length === 0 && (
              <div className="empty" style={{ ...cardStyle, padding: '32px 24px', textAlign: 'center' }}>
                <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px', fontFamily: SF }}>
                  {tr('No alerts right now')}
                </p>
                <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: 0 }}>
                  {tr("That's good news. You'll see it here if your parent asks for help, goes quiet for a while, or shares a first meeting with a friend.")}
                </p>
              </div>
            )}

            <div className="rows">
            {alerts.map(a => {
              const kind = ALERT_KINDS[a.type] || { label: tr('Update'), color: 'var(--ink-3)' };
              // Name the parent, as the app does: SOS, quiet and first-meeting
              // sentences have no subject ("Pressed the SOS button…") and a
              // family member can link several parents. Only the Sealed box
              // kinds open with the name, so only they skip the line; every
              // other kind, including any new one, always says whose news it is.
              const opensWithName =
                NAME_FIRST_KINDS.has(a.type) && Boolean(a.body?.startsWith(`${a.elderName} `));
              const named = Boolean(a.elderName) && !opensWithName;
              return (
                <div key={a.id} className="news" style={cardStyle}>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '10px', flexWrap: 'wrap' }}>
                    <span style={{
                      fontSize: 'var(--text-sm)', fontWeight: 600, color: kind.color,
                      border: `1px solid color-mix(in srgb, ${kind.color} 30%, transparent)`,
                      background: `color-mix(in srgb, ${kind.color} 7%, transparent)`,
                      borderRadius: '9999px', padding: '4px 12px', whiteSpace: 'nowrap',
                    }}>
                      {kind.label}
                    </span>
                    {a.createdAt && (
                      <span style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-4)' }}>{friendlyDate(a.createdAt)}</span>
                    )}
                  </div>
                  <div className="news-what">
                  {named && (
                    <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)', margin: '12px 0 0', lineHeight: 1.5 }}>
                      <PersonLink userId={a.elderId}>{a.elderName}</PersonLink>
                    </p>
                  )}
                  <p style={{ fontSize: '16px', fontWeight: named ? 400 : 600, color: 'var(--ink)', margin: named ? '2px 0 0' : '12px 0 0', lineHeight: 1.5 }}>
                    {a.body}
                  </p>
                  </div>
                </div>
              );
            })}
            </div>
          </div>
        </BlurFade>
        )}
      </main>
    </div>
  );
}
