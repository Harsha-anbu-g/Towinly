import { useEffect, useState, useRef } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import NavBar from '../components/NavBar';
import PersonLink from '../components/PersonLink';
import TrustJourney from '../components/TrustJourney';
import HelperFamilyUpdates from '../components/HelperFamilyUpdates';
import ListSearch, { SearchMiss } from '../components/ListSearch';
import { filterByQuery } from '../lib/searchFilter';
import { helpReason } from '../lib/helpReason';
import LoadFailed from '../components/LoadFailed';
import PausedCard from '../components/PausedCard';
import SegmentedTabs, { SegmentEmpty } from '../components/SegmentedTabs';
import BlurFade from '../components/magic/BlurFade';
import LocationPrompt from '../components/LocationPrompt';
import LocationPrimer from '../components/LocationPrimer';
import LocationBlocked from '../components/LocationBlocked';
import { saveProfileLocation } from '../api/profile';
import * as friendsApi from '../api/connections';
import * as requestsApi from '../api/needs';
import { listFamilyBehindMe } from '../api/family';
import { useToast } from '../context/useToast';
import { useAuth } from '../context/useAuth';
import { useSeenIds } from '../lib/useSeenIds';
import Avatar from '../components/ui/Avatar';
import DiscoverCard from '../components/DiscoverCard';
import { parseServerDate } from '../lib/utils';
import { closeAndFocus } from '../lib/focusBack';
import { toInitials } from '../lib/initials';
import { useOpenTabInView } from '../lib/useOpenTabInView';
import { tr } from '../i18n';
import Spoken from '../components/Spoken';
import { useWide } from '../lib/useWide';

function TabBadge({ count }) {
  if (!count) return null;
  return (
    <span aria-hidden="true" className="dash-tab-badge" style={{
      background: 'var(--badge-red)', color: 'var(--canvas)',
    }}>{count}</span>
  );
}

function StarPicker({ value, onChange }) {
  const SFT = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;
  return (
    <div style={{ display: 'flex', gap: '8px' }}>
      {[1,2,3,4,5].map(n => (
        <button
          key={n}
          type="button"
          onClick={() => onChange(n)}
          aria-label={n === 1 ? tr('1 star') : tr('{n} stars', { n })}
          aria-pressed={n <= value}
          style={{
            background: 'none', border: 'none', cursor: 'pointer',
            fontSize: '32px', padding: '6px', lineHeight: 1,
            color: n <= value ? 'var(--star-gold)' : 'var(--border)',
            transition: 'color 0.1s',
            fontFamily: SFT,
          }}
        >
          ★
        </button>
      ))}
    </div>
  );
}

const TRUST_LEVEL_ORDER = { DISCOVERED: 1, MESSAGING: 2, PHONE_CALL: 3, VIDEO_CALL: 4, VERIFIED: 5, FIRST_MEET: 6, TRUSTED: 7 };
const STATUS_ORDER = { ACTIVE: 0, PENDING: 1 };
const sortConnections = (a, b) => {
  const aS = STATUS_ORDER[a.status] ?? 2;
  const bS = STATUS_ORDER[b.status] ?? 2;
  if (aS !== bS) return aS - bS;
  return (TRUST_LEVEL_ORDER[b.currentTrustLevel] ?? 0) - (TRUST_LEVEL_ORDER[a.currentTrustLevel] ?? 0);
};

const NEED_STATUS_ORDER = { OPEN: 0, ASSIGNED: 1, COMPLETED: 2, CANCELLED: 3 };
const sortNeeds = (a, b) => {
  const aS = NEED_STATUS_ORDER[a.status] ?? 4;
  const bS = NEED_STATUS_ORDER[b.status] ?? 4;
  if (aS !== bS) return aS - bS;
  if (a.status === 'OPEN' && b.status === 'OPEN') {
    return (a.urgency === 'URGENT' ? 0 : 1) - (b.urgency === 'URGENT' ? 0 : 1);
  }
  return 0;
};

const fmtPhone = (p) => { const d = (p || '').replace(/\D/g, ''); return d.length === 11 && d.startsWith('1') ? `+1 (${d.slice(1, 4)}) ${d.slice(4, 7)}-${d.slice(7)}` : p; };


// Plain, everyday words for the help categories.
const CATEGORY = {
  get COMPANIONSHIP() { return tr('Company'); },
  get TRANSPORTATION() { return tr('Rides'); },
  get ERRANDS() { return tr('Shopping'); },
  get CLEANING() { return tr('Cleaning'); },
  get OTHER() { return tr('Other'); },
};
const catLabel = (c) => CATEGORY[c] || c;

// Review tags are saved in English; tr() shows them in the reader's language.
const EMPTY_REVIEW = { rating: 5, tags: [], comment: '', safetyConcern: false };
const REVIEW_TAGS = ['Friendly', 'Punctual', 'Respectful', 'Helpful', 'Patient'];

// Plain, everyday relative time — "just now", "2 days ago", "3 weeks ago" —
// so a helper can see how fresh (or stale) a request is at a glance.
function postedAgo(iso) {
  const date = parseServerDate(iso);
  if (!date) return '';
  const secs = Math.floor((Date.now() - date.getTime()) / 1000);
  if (secs < 60) return tr('just now');
  const m = Math.floor(secs / 60);
  if (m < 60) return m === 1 ? tr('1 minute ago') : tr('{mins} minutes ago', { mins: m });
  const h = Math.floor(m / 60);
  if (h < 24) return h === 1 ? tr('1 hour ago') : tr('{hours} hours ago', { hours: h });
  const d = Math.floor(h / 24);
  if (d < 7) return d === 1 ? tr('1 day ago') : tr('{days} days ago', { days: d });
  const w = Math.floor(d / 7);
  if (w < 5) return w === 1 ? tr('1 week ago') : tr('{weeks} weeks ago', { weeks: w });
  const mo = Math.floor(d / 30);
  return mo === 1 ? tr('1 month ago') : tr('{months} months ago', { months: mo });
}

// One request card, shared by all three Browse Needs sub-tabs. The action area
// on the right derives entirely from the request's own status + the helper's
// application status, so the same card works in Available / Applied / Completed.
function NeedCard({ need, index, applying, withdrawing, onApply, onWithdraw, onOpenProfile }) {
  const mine = need.myApplicationStatus;                 // null | PENDING | ACCEPTED | REJECTED
  const isCompleted = need.status === 'COMPLETED';
  const greenPill = { height: '40px', display: 'inline-flex', alignItems: 'center', gap: '8px', padding: '0 18px', background: 'var(--surface-2)', color: 'var(--green-deep)', borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600 };
  const check = <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="var(--green-deep)" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round"><polyline points="20 6 9 17 4 12"/></svg>;
  return (
    <div style={{
      background: 'var(--canvas)', borderRadius: '18px', padding: '20px',
      border: '1px solid var(--border)',
      animation: `fadeSlideUp 0.24s cubic-bezier(0.16, 1, 0.3, 1) ${index * 0.05}s both`,
    }}>
      <div className="offer" style={{ display: 'flex', alignItems: 'flex-start', justifyContent: 'space-between', gap: '14px', flexWrap: 'wrap' }}>
        <div className="offer-text" style={{ flex: '1 1 140px', minWidth: 0 }}>
          <div>
          <p style={{ fontFamily: 'var(--font-display)', fontWeight: 400, fontSize: 'var(--text-base)', letterSpacing: '-0.01em', color: 'var(--ink)', margin: 0, lineHeight: 1.3 }}>{need.title}</p>
          {need.description && <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate-dark)', margin: '10px 0 0', lineHeight: 1.5, whiteSpace: 'pre-line' }}>{need.description}</p>}
          </div>
          <div className="offer-by">
          <div style={{ display: 'flex', gap: '6px', marginTop: '12px', flexWrap: 'wrap', alignItems: 'center' }}>
            <span style={{ fontSize: 'var(--text-xs)', fontWeight: 600, background: 'var(--surface-2)', color: 'var(--ink-slate)', padding: '4px 11px', borderRadius: '9999px' }}>{catLabel(need.category)}</span>
            {need.urgency === 'URGENT' && (
              <span style={{ fontSize: 'var(--text-xs)', fontWeight: 600, background: 'var(--surface-2)', color: 'var(--ink-slate-dark)', padding: '4px 11px', borderRadius: '9999px', display: 'inline-flex', alignItems: 'center', gap: '6px' }}>
                <span style={{ width: '6px', height: '6px', borderRadius: '50%', background: 'var(--red)' }} />{tr('Urgent')}
              </span>
            )}
            <span style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)' }}>
              {need.distanceKm != null ? tr('{km} km', { km: Math.round(need.distanceKm * 10) / 10 }) + ' · ' : ''}{tr('Posted by')}{' '}
              {need.elderId ? (
                <button onClick={() => onOpenProfile(need.elderId)}
                  style={{ background: 'none', border: 'none', padding: 0, font: 'inherit', color: 'var(--blue-deep)', fontWeight: 600, cursor: 'pointer', textDecoration: 'underline', textUnderlineOffset: '2px' }}>
                  {need.elderName}
                </button>
              ) : need.elderName}
              {need.createdAt ? `, ${postedAgo(need.createdAt)}` : ''}
            </span>
          </div>
          {/* A request a family member wrote for their parent says so here. The
              helper is about to answer it, so they should know whose words these
              are before they reply — the job is still the elder's. */}
          {need.actedByName && (
            <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--gold-deep)', margin: '8px 0 0', lineHeight: 1.4 }}>
              {tr('Asked by {actedByName}, for {elderName}', { actedByName: need.actedByName, elderName: need.elderName })}
            </p>
          )}
          </div>
        </div>
        <div className="card-actions offer-do" style={{ flexShrink: 0, display: 'flex', flexDirection: 'column', alignItems: 'flex-end', gap: '6px' }}>
          {isCompleted ? (
            <span style={greenPill}>{check}{tr('Completed')}</span>
          ) : mine === 'ACCEPTED' ? (
            <span style={greenPill}>{check}{tr("You're helping")}</span>
          ) : mine === 'PENDING' ? (
            <>
              <span style={{ height: '40px', display: 'inline-flex', alignItems: 'center', padding: '0 18px', background: 'var(--surface-2)', color: 'var(--ink-slate)', borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600 }}>{tr('Waiting to hear back')}</span>
              <span style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', textAlign: 'right', maxWidth: '230px', lineHeight: 1.4 }}>{tr('The elder reviews all helpers and picks one.')}</span>
              <button onClick={() => onWithdraw(need.id)} disabled={withdrawing === need.id}
                style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', background: 'none', border: 'none', cursor: 'pointer', padding: '13px 10px', minHeight: '44px' }}>{' '}{tr('Withdraw')}
              </button>
            </>
          ) : (
            <button className="do" onClick={() => onApply(need.id)} disabled={applying === need.id}
              style={{ height: '44px', padding: '0 24px', background: 'var(--blue-wash)', color: 'var(--blue-deep)', border: '1px solid var(--blue-soft)', borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: 'inherit', cursor: applying === need.id ? 'default' : 'pointer' }}>
              {applying === need.id ? tr('Sending…') : tr('Offer to Help')}
            </button>
          )}
        </div>
      </div>
    </div>
  );
}

function TabIcon({ id }) {
  // Stroke comes from CSS (currentColor), so the icon always matches its word.
  const svgProps = {
    width: 18, height: 18,
    viewBox: '0 0 24 24',
    fill: 'none',
    strokeWidth: '2.1',
    strokeLinecap: 'round',
    strokeLinejoin: 'round',
    'aria-hidden': true,
  };
  if (id === 'connections') return (
    <svg {...svgProps}>
      <path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/>
      <circle cx="9" cy="7" r="4"/>
      <path d="M23 21v-2a4 4 0 0 0-3-3.87"/>
      <path d="M16 3.13a4 4 0 0 1 0 7.75"/>
    </svg>
  );
  if (id === 'discover') return (
    <svg {...svgProps}>
      <circle cx="11" cy="11" r="8"/>
      <line x1="21" y1="21" x2="16.65" y2="16.65"/>
    </svg>
  );
  if (id === 'browse') return (
    <svg {...svgProps}>
      <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/>
      <polyline points="14 2 14 8 20 8"/>
    </svg>
  );
  if (id === 'requests') return (
    <svg {...svgProps}>
      <path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/>
      <circle cx="9" cy="7" r="4"/>
      <line x1="19" y1="8" x2="19" y2="14"/>
      <line x1="22" y1="11" x2="16" y2="11"/>
    </svg>
  );
  return null;
}

export default function HelperDashboard() {
  const navigate = useNavigate();
  const { toast } = useToast();
  const { user } = useAuth();
  const seenConn = useSeenIds(user?.userId, 'connections');
  const seenNeeds = useSeenIds(user?.userId, 'needs');
  const [connections, setConnections] = useState([]);
  const [familyBehind, setFamilyBehind] = useState([]);
  const [needs, setNeeds] = useState([]);
  const [myApplications, setMyApplications] = useState([]);
  const [elders, setElders] = useState([]);
  // Other helpers nearby, to be friends who just chat (PEER connections).
  const [helperPeers, setHelperPeers] = useState([]);
  const eldersRun = useRef(0);
  const peersRun = useRef(0);
  const [helperPeersState, setHelperPeersState] = useState('idle'); // idle | loading | error | ready
  const [discovering, setDiscovering] = useState(false);
  const [discoverError, setDiscoverError] = useState(false);
  const [needsPlace, setNeedsPlace] = useState(false);
  // Which tab/section is open lives in the URL (?tab=…&eseg=…) so a full page
  // refresh restores the view the user was on instead of snapping back to the
  // default. replace:true keeps tab switches out of the back-button history.
  const [searchParams, setSearchParams] = useSearchParams();
  const setParam = (key, value) => setSearchParams(prev => {
    const next = new URLSearchParams(prev);
    if (value == null) next.delete(key); else next.set(key, value);
    return next;
  }, { replace: true });
  const tab = searchParams.get('tab') || 'connections';
  const wide = useWide();
  const setTab = (next) => setSearchParams(prev => {
    const p = new URLSearchParams(prev);
    p.set('tab', next);
    p.delete('eseg');
    p.delete('bseg');
    p.delete('fseg');
    return p;
  }, { replace: true });
  // Sub-filter for My Elders. Param absent (null) = follow the smart default.
  const eldersSeg = searchParams.get('eseg');
  const setEldersSeg = (next) => setParam('eseg', next);
  // Sub-filter for Browse Needs: available | applied | completed.
  const browseSeg = searchParams.get('bseg') || 'available';
  const setBrowseSeg = (next) => setParam('bseg', next);
  // Sub-filter for Add Friends: invites | requested | find.
  const friendsSeg = searchParams.get('fseg') || 'find';
  const setFriendsSeg = (next) => setParam('fseg', next);
  const [applying, setApplying] = useState(null);
  const [connectingTo, setConnectingTo] = useState(null);
  const [endingConn, setEndingConn] = useState(null);
  const tabRow = useOpenTabInView(tab);
  const [connectError, setConnectError] = useState({});
  const [respondingConn, setRespondingConn] = useState(null);
  const [confirmingTrust, setConfirmingTrust] = useState(null);
  const [reviewingConn, setReviewingConn] = useState(null);
  const [reviewForm, setReviewForm] = useState(EMPTY_REVIEW);
  const [submittingReview, setSubmittingReview] = useState(false);
  const [reviewedConns, setReviewedConns] = useState(new Set());
  const [loading, setLoading] = useState(true);
  const [friendsFailed, setFriendsFailed] = useState(false);
  const [needsFailed, setNeedsFailed] = useState(false);
  const [needsLoaded, setNeedsLoaded] = useState(false);
  const [appliedLoaded, setAppliedLoaded] = useState(false);
  const [withdrawing, setWithdrawing] = useState(null);
  const needsRun = useRef(0);
  const [elderQuery, setElderQuery] = useState('');
  const [appliedFailed, setAppliedFailed] = useState(false);
  const [location, setLocation] = useState(null);
  const [locationStatus, setLocationStatus] = useState('idle');
  const [radiusKm, setRadiusKm] = useState(25);

  async function loadNeeds(loc) {
    const run = ++needsRun.current;
    const isLatest = () => run === needsRun.current;
    try {
      const found = await requestsApi.findOpenRequests(loc ?? location, radiusKm);
      if (!isLatest()) return;
      setNeeds(found);
      setNeedsFailed(false);
    } catch { if (isLatest()) setNeedsFailed(true); }
    if (isLatest()) setNeedsLoaded(true);
  }
  async function loadMyApplications() {
    try { setMyApplications(await requestsApi.listMyApplications()); setAppliedFailed(false); } catch { setAppliedFailed(true); }
    setAppliedLoaded(true);
  }
  async function loadConnections(silent = false) {
    if (!silent) setLoading(true);
    try { setConnections(await friendsApi.listMyConnections()); setFriendsFailed(false); } catch { setFriendsFailed(true); }
    finally { if (!silent) setLoading(false); }
    // Who stands behind each elder friendship — derived server-side from the
    // elder's share switch, so the card only ever names people who could
    // already reach this helper.
    try { setFamilyBehind(await listFamilyBehindMe()); } catch { /* keep last list */ }
  }
  async function loadElders(loc) {
    const run = ++eldersRun.current;
    const isLatest = () => run === eldersRun.current;
    setDiscovering(true);
    setDiscoverError(false);
    setNeedsPlace(false);
    try {
      const coords = loc ?? location;
      const found = await friendsApi.discoverElders(coords, radiusKm);
      if (isLatest()) setElders(found);
    } catch (err) {
      if (isLatest()) {
        setDiscoverError(true);
        setNeedsPlace(err?.response?.status === 400);
      }
    } finally {
      if (isLatest()) setDiscovering(false);
    }
    if (isLatest()) loadHelperPeers(loc ?? location);
  }

  // The second list on Add Friends: other helpers, friends who just chat.
  async function loadHelperPeers(coords) {
    const run = ++peersRun.current;
    setHelperPeersState('loading');
    try {
      const found = await friendsApi.discoverHelpers(coords, radiusKm);
      if (run !== peersRun.current) return;
      setHelperPeers(found);
      setHelperPeersState('ready');
    } catch {
      if (run !== peersRun.current) return;
      setHelperPeers([]);
      setHelperPeersState('error');
    }
  }

  // Bumble-style: don't fire the OS popup cold. If permission was already
  // granted, get location silently. If not yet decided, show our primer first.
  // If blocked, fall back to the type-your-town box.
  function initLocation() {
    if (!navigator.geolocation) { setLocationStatus('denied'); loadNeeds(); return; }
    if (!navigator.permissions?.query) { setLocationStatus('primer'); return; }
    navigator.permissions.query({ name: 'geolocation' }).then(p => {
      if (p.state === 'granted') requestLocation();
      else if (p.state === 'denied') { setLocationStatus('blocked'); loadNeeds(); }
      else setLocationStatus('primer');
    }).catch(() => setLocationStatus('primer'));
  }

  function requestLocation() {
    if (!navigator.geolocation) { setLocationStatus('denied'); loadNeeds(); return; }
    setLocationStatus('asking');
    navigator.geolocation.getCurrentPosition(
      pos => {
        const loc = { lat: pos.coords.latitude, lng: pos.coords.longitude };
        setLocation(loc); setLocationStatus('granted');
        saveProfileLocation(loc).catch(() => {});
        loadNeeds(loc);
        loadElders(loc);
      },
      err => {
        // err.code: 1 = PERMISSION_DENIED (blocked), 2 = POSITION_UNAVAILABLE, 3 = TIMEOUT.
        // A blocked permission is a setting the user must change — say so, don't
        // silently drop to the type-your-town box; other failures fall back to manual.
        console.warn('Geolocation failed:', err.code, err.message);
        setLocationStatus(err.code === 1 ? 'blocked' : 'denied');
        loadNeeds();
      },
      // Prefer the GPS chip and give a cold fix time before falling back
      { enableHighAccuracy: true, timeout: 15000, maximumAge: 60000 }
    );
  }

  useEffect(() => {
    if (tab !== 'connections' && tab !== 'requests') loadConnections();
    initLocation();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (tab === 'connections' || tab === 'requests') loadConnections();
    if (tab === 'browse' || tab === 'connections') loadMyApplications();
  }, [tab]);

  useEffect(() => {
    if (tab === 'browse') loadNeeds();
    if (tab === 'requests') loadElders();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tab, radiusKm]);

  // Refetch when the window regains focus, so actions taken in another tab
  // (e.g. an elder posting a request) show up without a manual refresh.
  // Silent: swapping the lists for a spinner on every focus would be jarring.
  // Re-registered on location/radius change so loadNeeds sees fresh coords.
  useEffect(() => {
    const onFocus = () => { loadNeeds(); loadMyApplications(); loadConnections(true); };
    window.addEventListener('focus', onFocus);
    window.addEventListener('towinly:changed', onFocus);
    return () => {
      window.removeEventListener('focus', onFocus);
      window.removeEventListener('towinly:changed', onFocus);
    };
  // location/radius are the real inputs; the loaders themselves are re-created
  // each render and would churn the listener if listed.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [location, radiusKm]);

  async function withdrawApplication(needId) {
    setWithdrawing(needId);
    try {
      await requestsApi.withdrawApplication(needId);
      await Promise.all([loadNeeds(), loadMyApplications()]);
      toast.info(tr('Application withdrawn.'));
    } catch (err) {
      toast.error(err?.response?.data?.message || tr('Could not withdraw. Try again.'));
      if (err?.response) { loadNeeds(); loadMyApplications(); }
    } finally { setWithdrawing(null); }
  }

  async function apply(needId) {
    setApplying(needId);
    try {
      await requestsApi.applyForHelpRequest(needId);
      toast.success(tr('Application sent'));
      await Promise.all([loadNeeds(), loadMyApplications()]);
    } catch (err) {
      toast.error(err?.response?.data?.message || tr('Could not apply.'));
      if (err?.response) { loadNeeds(); loadMyApplications(); }
    } finally { setApplying(null); }
  }

  async function connectToElder(elderId) {
    setConnectingTo(elderId);
    setConnectError(prev => ({ ...prev, [elderId]: null }));
    try {
      const asked = await friendsApi.sendConnectionRequest(elderId);
      if (asked?.id) setConnections(prev => [...prev.filter(c => c.id !== asked.id), asked]);
      await loadConnections(true);
    } catch (err) {
      setConnectError(prev => ({ ...prev, [elderId]: err?.response?.data?.message || tr('Could not connect.') }));
      loadConnections(true);
    } finally { setConnectingTo(null); }
  }

  async function respondToConnection(connId, accept) {
    setRespondingConn(connId);
    try {
      await friendsApi.respondToConnection(connId, accept);
      if (accept) toast.success(tr('Connection accepted'));
      await loadConnections(true);
    }
    catch (err) {
      toast.error(err?.response?.data?.message || tr('Could not respond to request.'));
      if (err?.response) loadConnections(true);
    }
    finally { setRespondingConn(null); }
  }

  async function endConnection(connId) {
    try {
      await friendsApi.endConnection(connId);
      toast.info(tr('Connection ended.'));
      await loadConnections(true);
    } catch (err) {
      toast.error(err?.response
        ? err.response.data?.message || tr('Could not end connection.')
        : tr('We could not tell if that friendship was ended. Please look at your list.'));
      loadConnections(true);
    }
  }

  async function confirmTrust(connId) {
    setConfirmingTrust(connId);
    try {
      await friendsApi.confirmTrust(connId);
      toast.success(tr('Trust level confirmed'));
      await loadConnections(true);
    }
    catch (err) {
      toast.error(err?.response?.data?.message || tr('Could not advance trust level. Try again.'));
      if (err?.response) loadConnections(true);
    }
    finally { setConfirmingTrust(null); }
  }


  async function submitElderReview(conn) {
    setSubmittingReview(true);
    try {
      await friendsApi.submitReview({ revieweeId: conn.otherUserId, ...reviewForm, comment: reviewForm.comment || null });
      setReviewedConns(prev => new Set([...prev, conn.id]));
      setReviewingConn(null);
      setReviewForm(EMPTY_REVIEW);
      toast.success(tr('Review submitted'));
    } catch (err) { toast.error(err?.response?.data?.message || tr('Could not submit review.')); }
    finally { setSubmittingReview(false); }
  }

  // Only ACTIVE connections count as "Connected" — a pending request must not
  // show the Connected badge in Discover.
  const connectedElderIds = new Set(connections.filter(c => ['ACTIVE', 'PAUSED'].includes(c.status)).map(c => c.otherUserId));

  // Pending connection requests, split for the dedicated Requests tab:
  //   incoming = invites this helper needs to answer (Accept / Decline)
  //   sent     = requests this helper made, waiting on the elder
  const incomingRequests = connections.filter(c => c.status === 'PENDING' && !c.initiatedByMe);
  const sentRequests = connections.filter(c => c.status === 'PENDING' && c.initiatedByMe);
  const requestsBadge = incomingRequests.length;
  // Elders this helper has already sent a friend request to — show "Requested"
  // (grey) on their Find New Elders card even after a page reload.
  const requestedElderIds = new Set(sentRequests.map(c => c.otherUserId));
  const inviteFrom = id => incomingRequests.find(c => c.otherUserId === id);
  const friendsUnknown = friendsFailed && connections.length === 0;
  const addOrAccept = id => {
    if (friendsUnknown) {
      toast.error(tr("We couldn't load this right now. Please check your connection and try again."));
      return loadConnections();
    }
    const invite = inviteFrom(id);
    return invite ? respondToConnection(invite.id, true) : connectToElder(id);
  };
  const statusFor = id => connectedElderIds.has(id) ? 'connected'
    : inviteFrom(id) ? 'invited'
    : requestedElderIds.has(id) ? 'requested'
    : null;
  const friendsSegments = [
    { id: 'find',      label: tr('Find Friends') },
    { id: 'invites',   label: tr('New Invites'),      count: incomingRequests.length, notify: true },
    { id: 'requested', label: tr('Requested'),        count: sentRequests.length },
  ];

  // My Elders badge now tracks only established (ACTIVE) connections — pending
  // requests carry their own badge on the Requests tab.
  // Only elder friendships badge My Elders: helper friends (PEER) just chat.
  const connTokens = connections.filter(c => c.status === 'ACTIVE' && !['PEER', 'FAMILY'].includes(c.type)).map(c => `${c.id}:${c.status}`);
  const needTokens = needs.map(n => n.id);
  const connBadge = seenConn.unseenCount(connTokens);
  const browseBadge = seenNeeds.unseenCount(needTokens);

  useEffect(() => {
    if (tab === 'connections') seenConn.markSeen(connTokens);
    if (tab === 'browse') seenNeeds.markSeen(needTokens);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tab, connections, needs]);

  const tabs = [
    ['connections', tr('My Elders'), connBadge],
    ['browse', tr('Offer Help'), browseBadge],
    ['requests', tr('Add Friends'), requestsBadge],
  ];

  const RadiusBar = ({ forHelp = false }) => locationStatus === 'primer' ? null : (
    <div className="near-bar" style={{ background: 'var(--canvas)', borderRadius: '14px', padding: '12px 16px', display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '12px', border: '1px solid var(--border)', flexWrap: 'wrap' }}>
      <span style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: 'var(--text-sm)', color: 'var(--ink-slate-dark)' }}>
        <svg aria-hidden width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round"><path d="M21 10c0 7-9 13-9 13s-9-6-9-13a9 9 0 0 1 18 0z"/><circle cx="12" cy="10" r="3"/></svg>
        {locationStatus === 'asking' && tr('Getting your location...')}
        {locationStatus === 'granted' && (forHelp
          ? tr('Showing help within {radiusKm} km of you', { radiusKm })
          : tr('Showing elders within {radiusKm} km of you', { radiusKm }))}
        {locationStatus === 'denied' && (forHelp ? tr('Location unavailable, showing all help')
          : needsPlace || discoverError ? tr('Location is turned off')
            : tr('Location off. Showing people near your saved town.'))}
        {locationStatus === 'blocked' && tr('Location is turned off for this site')}
        {locationStatus === 'idle' && tr('Detecting location...')}
      </span>
      {locationStatus === 'granted' && (
        <select value={radiusKm} onChange={e => setRadiusKm(Number(e.target.value))}
          aria-label={tr('Search distance in kilometres')}
          style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--blue-deep)', background: 'var(--canvas)', border: '1px solid var(--blue-soft)', borderRadius: '9999px', padding: '6px 12px', cursor: 'pointer' }}>
          {[5,10,25,50,100].map(v => <option key={v} value={v}>{tr('{v} km', { v })}</option>)}
        </select>
      )}
    </div>
  );

  // When GPS is denied, a typed address resolves a location; reload both lists so
  // whichever tab the helper is on fills in immediately.
  function onLocationResolved(loc) {
    const coords = { lat: loc.lat, lng: loc.lng };
    setLocation(coords);
    setLocationStatus('granted');
    loadNeeds(coords);
    loadElders(coords);
  }

  // ── My Elders — classify connections by trust state (mirrors the elder view) ──
  // Family coordination connections never show as their own card — they render
  // as a row under the elder they belong to (matched via /family/behind-me).
  // PEER rows are other helpers, friends who just chat: they live under
  // Messages > Friends, never among elders.
  const elderConnections = connections.filter(c => c.type !== 'FAMILY' && c.type !== 'PEER');
  const friendships = elderConnections.filter(c => c.status === 'ACTIVE' || c.status === 'PAUSED');
  const elderCounts = {
    active:   friendships.filter(c => c.currentTrustLevel === 'TRUSTED').length,
    building: friendships.filter(c => c.currentTrustLevel !== 'TRUSTED').length,
  };
  const eldersDefault = 'building';
  const activeEldersSeg = eldersSeg ?? eldersDefault;
  const elderSegments = [
    { id: 'building', label: tr('Building Trust'), count: elderCounts.building },
    { id: 'active',   label: tr('Trusted Elders'), count: elderCounts.active },
  ];
  const inSegment = filterByQuery(
    friendships
      .filter(c => (c.currentTrustLevel === 'TRUSTED') === (activeEldersSeg !== 'building'))
      .sort(sortConnections),
    elderQuery,
    c => [c.otherUserName],
  );
  const visibleConnections = inSegment.filter(c => c.status === 'ACTIVE');
  const pausedConnections = inSegment.filter(c => c.status === 'PAUSED');
  const eldersEmptyText = {
    active:   tr('No fully trusted elders yet. As your trust grows with an elder, they\'ll appear here.'),
    building: tr('No connections in progress. Reach out to an elder to start building trust together.'),
  }[activeEldersSeg];

  // ── Browse Needs — split into Available / Applied / Completed ──
  // Available = open requests nearby I haven't applied to yet.
  // Applied    = requests I've offered to help with that are still live.
  // Completed  = requests I helped with that the elder has marked done.
  const availableNeeds = [...needs].filter(n => !n.myApplicationStatus).sort(sortNeeds);
  const appliedNeeds = myApplications.filter(n =>
    (n.status === 'OPEN' || n.status === 'ASSIGNED') &&
    (n.myApplicationStatus === 'PENDING' || n.myApplicationStatus === 'ACCEPTED'));
  const completedNeeds = myApplications.filter(n =>
    n.status === 'COMPLETED' && n.myApplicationStatus === 'ACCEPTED');
  const browseSegments = [
    { id: 'available', label: tr('Available'), count: availableNeeds.length },
    { id: 'applied',   label: tr('Applied'),   count: appliedNeeds.length },
    { id: 'completed', label: tr('Completed'), count: completedNeeds.length },
  ];
  const browseList = { available: availableNeeds, applied: appliedNeeds, completed: completedNeeds }[browseSeg];

  // One pending-request card, shared by the Requests tab. Incoming invites get
  // Accept / Decline; requests this helper sent show a quiet "Requested" pill.
  function renderPendingCard(conn, i) {
    const isIncoming = !conn.initiatedByMe;
    const name = conn.otherUserName || tr('Elder');

    if (isIncoming) {
      return (
        <div key={conn.id} className="req" style={{
          background: 'var(--canvas)', borderRadius: '18px', padding: '20px',
          border: '1px solid var(--blue-soft)',
          animation: `fadeSlideUp 0.24s cubic-bezier(0.16, 1, 0.3, 1) ${i * 0.05}s both`,
        }}>
          <div className="req-who" style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '12px' }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: '12px', minWidth: 0 }}>
              <PersonLink userId={conn.otherUserId} photo>
                <div style={{
                  width: '46px', height: '46px', borderRadius: '50%', flexShrink: 0,
                  background: 'var(--slate-tint)',
                  display: 'flex', alignItems: 'center', justifyContent: 'center',
                  fontSize: '16px', fontWeight: 600, color: 'var(--ink-slate)',
                }}>
                  {toInitials(name)}
                </div>
              </PersonLink>
              <div style={{ minWidth: 0 }}>
                <p style={{ fontFamily: 'var(--font-display)', fontWeight: 400, fontSize: 'var(--text-base)', letterSpacing: '-0.01em', color: 'var(--ink)', margin: 0 }}><PersonLink userId={conn.otherUserId}>{name}</PersonLink>{conn.otherUserAge != null ? <span style={{ fontFamily: 'var(--font-body)', fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', fontWeight: 500, marginLeft: '8px' }}>{tr('Age {otherUserAge}', { otherUserAge: conn.otherUserAge })}</span> : null}</p>
                <p style={{ fontSize: '13px', color: 'var(--ink-slate)', margin: '3px 0 0' }}>{tr('sent you a friend request')}</p>
                {conn.requestMessage && (
                  <p style={{ fontSize: '13px', color: 'var(--ink-slate)', fontStyle: 'italic', margin: '4px 0 0' }}>"{conn.requestMessage}"</p>
                )}
              </div>
            </div>
            <span style={{
              fontSize: 'var(--text-xs)', fontWeight: 600,
              color: 'var(--blue-deep)', background: 'var(--blue-tint)', border: '1px solid var(--blue-soft)',
              padding: '3px 10px', borderRadius: '9999px', flexShrink: 0,
            }}>{tr('New')}</span>
          </div>
          <div className="card-actions btn-row" style={{ display: 'flex', gap: '8px', marginTop: '14px' }}>
            <button onClick={() => respondToConnection(conn.id, true)} disabled={respondingConn === conn.id}
              style={{ flex: 1, height: '44px', background: 'var(--blue-wash)', color: 'var(--blue-deep)', border: '1px solid var(--blue-soft)', borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: 'inherit', cursor: 'pointer' }}>
              <Spoken words={tr('Accept {name}', { name: conn.otherUserName })}>
                {respondingConn === conn.id ? tr('Accepting…') : tr('Accept')}
              </Spoken>
            </button>
            <button onClick={() => respondToConnection(conn.id, false)} disabled={respondingConn === conn.id}
              style={{ flex: 1, height: '44px', background: 'var(--canvas)', color: 'var(--ink-slate)', border: '1px solid var(--border)', borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: 'inherit', cursor: 'pointer' }}>
              <Spoken words={tr('Decline {name}', { name: conn.otherUserName })}>
                {tr('Decline')}
              </Spoken>
            </button>
          </div>
        </div>
      );
    }

    // Outgoing / Requested
    return (
      <div key={conn.id} style={{
        background: 'var(--canvas)', borderRadius: '18px', padding: '18px 20px',
        border: '1px solid var(--border)',
        animation: `fadeSlideUp 0.24s cubic-bezier(0.16, 1, 0.3, 1) ${i * 0.05}s both`,
        display: 'flex', alignItems: 'center', gap: '14px',
      }}>
        <PersonLink userId={conn.otherUserId} photo>
          <div style={{
            width: '52px', height: '52px', borderRadius: '50%', flexShrink: 0,
            background: 'var(--surface-2)',
            display: 'flex', alignItems: 'center', justifyContent: 'center',
            fontSize: '18px', fontWeight: 600, color: 'var(--ink-slate)',
            border: '2px dashed var(--border)',
          }}>
            {toInitials(name)}
          </div>
        </PersonLink>
        <div style={{ flex: 1, minWidth: 0 }}>
          <p style={{ fontFamily: 'var(--font-display)', fontWeight: 400, fontSize: 'var(--text-base)', letterSpacing: '-0.01em', color: 'var(--ink)', margin: 0 }}><PersonLink userId={conn.otherUserId}>{name}</PersonLink>{conn.otherUserAge != null ? <span style={{ fontFamily: 'var(--font-body)', fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', fontWeight: 500, marginLeft: '8px' }}>{tr('Age {otherUserAge}', { otherUserAge: conn.otherUserAge })}</span> : null}</p>
          <p style={{ fontSize: '13px', color: 'var(--ink-slate)', margin: '4px 0 0', display: 'flex', alignItems: 'center', gap: '4px' }}>
            <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/></svg>
            {tr("Waiting for {name} to accept. They'll see your request in their Add Friends tab.", { name })}
          </p>
        </div>
        <span style={{
          fontSize: '13px', fontWeight: 600, color: 'var(--ink-slate)',
          background: 'var(--surface-2)', border: '1px solid var(--border)',
          padding: '6px 14px', borderRadius: '9999px', flexShrink: 0,
        }}>{tr('Requested')}</span>
      </div>
    );
  }

  const tabBar = (
    <div className="dash-tab-wrap">
      <div ref={tabRow} className="dash-tab-scroll" role="tablist" aria-orientation={wide ? 'vertical' : undefined} aria-label={tr('Dashboard sections')}>
        {tabs.map(([id, label, badge]) => {
          const active = tab === id;
          return (
            <button key={id} onClick={() => setTab(id)}
              role="tab"
              id={`dash-tab-${id}`}
              aria-selected={active}
              tabIndex={active ? 0 : -1}
              aria-label={badge ? tr('{label}, {badge} new', { label, badge }) : undefined}
              onKeyDown={(e) => {
                const ids = tabs.map(([tid]) => tid);
                const i = ids.indexOf(tab);
                let next = null;
                if (e.key === 'ArrowRight' || e.key === 'ArrowDown') next = ids[(i + 1) % ids.length];
                else if (e.key === 'ArrowLeft' || e.key === 'ArrowUp') next = ids[(i - 1 + ids.length) % ids.length];
                else if (e.key === 'Home') next = ids[0];
                else if (e.key === 'End') next = ids[ids.length - 1];
                if (next) { e.preventDefault(); setTab(next); document.getElementById(`dash-tab-${next}`)?.focus(); }
              }}
            >
              <TabIcon id={id} />
              {label}
              <TabBadge count={badge} />
            </button>
          );
        })}
      </div>
    </div>
  );

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)', fontFamily: "-apple-system, 'SF Pro Text', system-ui, sans-serif" }}>
      <NavBar tabs={tabBar} />

      <main className="dash-content">
        <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
          {/* My Elders tab (landing) */}
          {tab === 'connections' && (
            <div role="tabpanel" aria-labelledby="dash-tab-connections" style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
              <h1 className="sr-only dash-title">
                {tr('My Elders')}
              </h1>
              {loading && (
                <div className="cards" style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
                  {[1,2].map(i => (
                    <div key={i} style={{ background: 'var(--surface)', borderRadius: '18px', height: '80px', animation: 'skeleton-pulse 1.5s ease-in-out infinite', animationDelay: `${i * 0.1}s` }} />
                  ))}
                </div>
              )}
              {!loading && friendsFailed && connections.length === 0 && <LoadFailed onRetry={() => loadConnections()} />}
              {!loading && !friendsFailed && connections.length === 0 && (
                <div className="empty" style={{ background: 'var(--canvas)', borderRadius: '18px', textAlign: 'center', padding: '48px 24px', border: '1px solid var(--border)' }}>
                  <div style={{ width: '48px', height: '48px', borderRadius: '14px', background: 'var(--surface)', border: '1px solid var(--blue-soft)', display: 'flex', alignItems: 'center', justifyContent: 'center', margin: '0 auto 16px' }}>
                    <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>
                  </div>
                  <p style={{ fontSize: '17px', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>{tr('No connections yet')}</p>
                  <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', marginBottom: '20px', maxWidth: '280px', margin: '0 auto 20px' }}>{tr('Find elders near you and send a friend request to get started.')}</p>
                  <button onClick={() => setTab('requests')} className="btn-primary" style={{ padding: '10px 24px', fontSize: 'var(--text-sm)' }}>
                    {tr('Add Friends')}
                  </button>
                </div>
              )}
              {!loading && connections.length > 0 && (
                <div className="list-bar">
                  <SegmentedTabs segments={elderSegments} value={activeEldersSeg} onChange={setEldersSeg} label={tr('My Elders sections')} />
                  {friendships.length > 0 && <ListSearch value={elderQuery} onChange={setElderQuery} />}
                </div>
              )}
              {!loading && friendships.length > 0 && inSegment.length === 0 && elderQuery.trim() && <SearchMiss query={elderQuery} />}
              {!loading && connections.length > 0 && inSegment.length === 0 && !elderQuery.trim() && (
                <SegmentEmpty icon={<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="1.9" strokeLinecap="round" strokeLinejoin="round"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>}>
                  {eldersEmptyText}
                </SegmentEmpty>
              )}
              <div className="rows">
              {visibleConnections.map((conn, i) => {
                const avatar = <Avatar name={conn.otherUserName} photoUrl={conn.otherUserPhotoUrl} size={48} />;
                return (
                <div key={conn.id} className="wide-card tie" style={{
                  background: 'var(--canvas)', borderRadius: '18px', padding: '22px',
                  border: '1px solid var(--border)',
                  animation: `fadeSlideUp 0.24s cubic-bezier(0.16, 1, 0.3, 1) ${i * 0.05}s both`,
                }}>
                <div className="wide-in">
                  <div className="wide-a">
                  {/* Identity row */}
                      <div style={{ display: 'flex', alignItems: 'center', gap: '14px' }}>
                        <button type="button" onClick={() => navigate(`/user/${conn.otherUserId}`)} aria-label={tr('View Profile')}
                          style={{ background: 'none', border: 'none', padding: 0, cursor: 'pointer', flexShrink: 0, borderRadius: '50%' }}>
                          {avatar}
                        </button>
                        <div style={{ flex: 1, minWidth: 0 }}>
                          <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flexWrap: 'wrap' }}>
                            <button type="button" onClick={() => navigate(`/user/${conn.otherUserId}`)} style={{ background: 'none', border: 'none', padding: 0, cursor: 'pointer', textAlign: 'left', fontFamily: 'var(--font-display)', fontWeight: 400, fontSize: 'var(--text-lg)', letterSpacing: '-0.02em', color: 'var(--ink)', margin: 0, minHeight: '44px' }}>{conn.otherUserName || tr('Elder')}</button>
                            {conn.otherUserAge != null && (
                              <span style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', fontWeight: 500 }}>{tr('Age {otherUserAge}', { otherUserAge: conn.otherUserAge })}</span>
                            )}
                            {conn.currentTrustLevel !== 'TRUSTED' && (
                              <span className="help-reason">{helpReason(conn, !appliedLoaded || appliedFailed ? null : myApplications, 'helper')}</span>
                            )}
                          </div>
                          {conn.otherUserPhone && (
                            <a href={`tel:${conn.otherUserPhone}`} style={{ fontSize: 'var(--text-sm)', color: 'var(--blue-deep)', margin: '2px 0 0', display: 'inline-flex', alignItems: 'center', gap: '8px', textDecoration: 'none', fontWeight: 500, padding: '8px 0', minHeight: '44px' }}>
                              <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="var(--ink-slate)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M22 16.92v3a2 2 0 0 1-2.18 2 19.79 19.79 0 0 1-8.63-3.07 19.5 19.5 0 0 1-6-6 19.79 19.79 0 0 1-3.07-8.67A2 2 0 0 1 4.11 2h3a2 2 0 0 1 2 1.72c.13.96.36 1.9.7 2.81a2 2 0 0 1-.45 2.11L8.09 9.91a16 16 0 0 0 6 6l1.27-1.27a2 2 0 0 1 2.11-.45c.91.34 1.85.57 2.81.7A2 2 0 0 1 22 16.92z"/></svg>
                              {fmtPhone(conn.otherUserPhone)}
                            </a>
                          )}
                        </div>
                      </div>

                      {/* Action bar */}
                          <div className="card-actions" style={{ display: 'flex', gap: '8px', marginTop: '14px', flexWrap: 'wrap' }}>
                            <button onClick={() => navigate(`/messages/${conn.id}`)} style={{ height: '44px', padding: '0 18px', background: 'var(--blue-wash)', color: 'var(--blue-deep)', border: '1px solid var(--blue-soft)', borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: 'inherit', cursor: 'pointer', display: 'inline-flex', alignItems: 'center', justifyContent: 'center', gap: '8px' }}>
                              <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round"><path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/></svg>
                              {tr('Message')}
                            </button>
                            {conn.currentTrustLevel === 'TRUSTED' && !reviewedConns.has(conn.id) && (
                              <button onClick={() => { setReviewForm(EMPTY_REVIEW); setReviewingConn(reviewingConn === conn.id ? null : conn.id); }} style={{ height: '44px', padding: '0 14px', background: 'var(--canvas)', color: 'var(--ink-slate)', border: '1px solid var(--border)', borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: 'inherit', cursor: 'pointer', display: 'inline-flex', alignItems: 'center', justifyContent: 'center', gap: '6px', whiteSpace: 'nowrap' }}>
                                <svg width="13" height="13" viewBox="0 0 24 24" style={{ fill: 'var(--star-gold)' }} stroke="none"><path d="M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z"/></svg>
                                {tr('Review')}
                              </button>
                            )}
                            {reviewedConns.has(conn.id) && (
                              <span style={{ height: '44px', padding: '0 12px', display: 'inline-flex', alignItems: 'center', gap: '6px', fontSize: 'var(--text-sm)', color: 'var(--green-deep)', fontWeight: 600 }}>
                                <svg width="13" height="10" viewBox="0 0 11 9" fill="none"><path d="M1 4.5L3.8 7.5L10 1" stroke="var(--green-deep)" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round"/></svg>
                                {tr('Reviewed')}
                              </span>
                            )}
                            {endingConn !== conn.id && (
                              <button id={`end-${conn.id}`} onClick={() => setEndingConn(conn.id)} className="btn-text" style={{ color: 'var(--danger-ink)', minHeight: '44px', marginLeft: 'auto' }}>{tr('End')}</button>
                            )}
                          </div>
                          {endingConn === conn.id && (
                          <div className="card-actions" style={{ display: 'flex', alignItems: 'center', gap: '8px', marginTop: '14px', flexWrap: 'wrap' }}>
                            <span style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', flex: 1, minWidth: '160px' }}>{conn.otherUserName ? tr('End your connection with {name}?', { name: conn.otherUserName }) : tr('End your connection with this elder?')}</span>
                            <button onClick={() => { setEndingConn(null); endConnection(conn.id); }} style={{ height: '44px', padding: '0 16px', background: 'var(--red-deep)', color: '#fff', border: 'none', borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600, cursor: 'pointer', fontFamily: 'inherit' }}>{tr('Yes, end')}</button>
                            <button autoFocus onClick={() => closeAndFocus(() => setEndingConn(null), `end-${conn.id}`)} style={{ height: '44px', padding: '0 16px', background: 'var(--canvas)', color: 'var(--ink-slate)', border: '1px solid var(--border)', borderRadius: '9999px', fontSize: 'var(--text-sm)', cursor: 'pointer', fontFamily: 'inherit' }}>{tr('Keep')}</button>
                          </div>
                          )}

                  {reviewingConn === conn.id && (
                    <div style={{ borderTop: '1px solid var(--hairline)', marginTop: '14px', paddingTop: '14px', display: 'flex', flexDirection: 'column', gap: '12px' }}>
                      <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)' }}>{conn.otherUserName ? tr('Rate {name}', { name: conn.otherUserName }) : tr('Rate this elder')}</p>
                      <StarPicker value={reviewForm.rating} onChange={r => setReviewForm(f => ({...f, rating: r}))} />
                      <div style={{ display: 'flex', flexWrap: 'wrap', gap: '8px' }}>
                        {REVIEW_TAGS.map(t => (
                          <button key={t} onClick={() => setReviewForm(f => ({
                            ...f, tags: f.tags.includes(t) ? f.tags.filter(x => x !== t) : [...f.tags, t]
                          }))} aria-pressed={reviewForm.tags.includes(t)} style={{
                            fontSize: 'var(--text-sm)', padding: '5px 14px', minHeight: '44px', borderRadius: '9999px', border: '1px solid', cursor: 'pointer', transition: 'background-color 0.15s ease-out, color 0.15s ease-out, border-color 0.15s ease-out', fontFamily: 'inherit',
                            borderColor: reviewForm.tags.includes(t) ? 'var(--action-fill)' : 'var(--border)',
                            background: reviewForm.tags.includes(t) ? 'var(--action-fill)' : 'var(--canvas)',
                            color: reviewForm.tags.includes(t) ? 'var(--action-ink)' : 'var(--ink-slate)',
                          }}>{tr(t)}</button>
                        ))}
                      </div>
                      <textarea value={reviewForm.comment} onChange={e => setReviewForm(f => ({...f, comment: e.target.value}))}
                        aria-label={tr('Any comments? (optional)')} placeholder={tr('Any comments? (optional)')} rows={2}
                        style={{ width: '100%', border: '1px solid var(--border)', borderRadius: '12px', padding: '10px 14px', fontSize: 'var(--text-sm)', fontFamily: 'inherit' }} />
                      <label style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', cursor: 'pointer' }}>
                        <input type="checkbox" checked={reviewForm.safetyConcern} onChange={e => setReviewForm(f => ({...f, safetyConcern: e.target.checked}))} />
                        {tr('Report a safety concern')}
                      </label>
                      <div className="btn-row" style={{ display: 'flex', gap: '8px' }}>
                        <button onClick={() => submitElderReview(conn)} disabled={submittingReview} className="btn-confirm" style={{ flex: 1, padding: '10px' }}>
                          {submittingReview ? tr('Submitting...') : tr('Submit Review')}
                        </button>
                        <button onClick={() => setReviewingConn(null)} className="btn-ghost">{tr('Cancel')}</button>
                      </div>
                    </div>
                  )}
                  </div>

                  <div className="wide-b">
                  {/* Trust Journey — only on active connections */}
                  {conn.status === 'ACTIVE' && conn.type !== 'FAMILY' && (
                    <TrustJourney
                      currentTrustLevel={conn.currentTrustLevel}
                      confirmedByMe={conn.confirmedByMe}
                      confirmedByOther={conn.confirmedByOther}
                      otherUserName={conn.otherUserName || 'them'}
                      isElder={false}
                      onConfirm={() => confirmTrust(conn.id)}
                      confirming={confirmingTrust === conn.id}
                    />
                  )}

                  {/* Updates for the family — only while the elder shares this friendship (US-003) */}
                  <HelperFamilyUpdates conn={conn} />

                  {/* The family standing behind this friendship — same server-side
                      derivation as their side, so this names exactly the people
                      who can already see it and message this helper. */}
                  {conn.status === 'ACTIVE' && conn.type !== 'FAMILY'
                    && familyBehind.some(f => f.connectionId === conn.id) && (
                    <div style={{ borderTop: '1px solid var(--hairline)', marginTop: '14px', paddingTop: '12px' }}>
                      <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', margin: '0 0 8px' }}>
                        {conn.otherUserName ? tr("{otherUserName}'s family", { otherUserName: conn.otherUserName }) : tr('Their family')}
                      </p>
                      {familyBehind.filter(f => f.connectionId === conn.id).map(f => {
                        // The family coordination connection (auto-materialized while
                        // the elder shares this friendship) carries the chat.
                        const famConn = connections.find(c =>
                          c.type === 'FAMILY' && c.status === 'ACTIVE' && c.otherUserId === f.familyUserId);
                        return (
                        <div key={f.familyUserId} style={{ display: 'flex', alignItems: 'center', gap: '10px', marginBottom: '6px' }}>
                          <PersonLink userId={f.familyUserId} photo>
                          {f.familyPhotoUrl ? (
                            <img src={f.familyPhotoUrl} alt="" style={{ width: '36px', height: '36px', borderRadius: '50%', objectFit: 'cover', flexShrink: 0 }} />
                          ) : (
                            <span aria-hidden style={{ width: '36px', height: '36px', borderRadius: '50%', background: 'var(--blue-wash)', color: 'var(--blue-deep)', display: 'inline-flex', alignItems: 'center', justifyContent: 'center', fontSize: 'var(--text-sm)', fontWeight: 600, flexShrink: 0 }}>
                              {(f.familyName || '?').charAt(0)}
                            </span>
                          )}
                          </PersonLink>
                          <div style={{ flex: 1, minWidth: 0 }}>
                            <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', margin: 0 }}>
                              <PersonLink userId={f.familyUserId}>{f.familyName}</PersonLink>
                              {f.relationship ? (
                                <span style={{ fontWeight: 400, color: 'var(--ink-slate)' }}>
                                  {', '}{conn.otherUserName
                                    ? tr("{name}'s {relationship}", { name: conn.otherUserName, relationship: f.relationship.toLowerCase() })
                                    : tr('their {relationship}', { relationship: f.relationship.toLowerCase() })}
                                </span>
                              ) : null}
                            </p>
                            <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: '2px 0 0', lineHeight: 1.4 }}>
                              {famConn
                                ? tr('You can message each other while this friendship stays shared.')
                                : tr('Can see how this friendship is going and may message you.')}
                            </p>
                          </div>
                          {famConn && (
                            <button onClick={() => navigate(`/messages/${famConn.id}`)} style={{ height: '44px', padding: '0 16px', background: 'var(--blue-wash)', color: 'var(--blue-deep)', border: '1px solid var(--blue-soft)', borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: 'inherit', cursor: 'pointer', display: 'inline-flex', alignItems: 'center', gap: '8px', flexShrink: 0 }}>
                              <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round"><path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/></svg>
                              {tr('Message')}
                            </button>
                          )}
                        </div>
                        );
                      })}
                    </div>
                  )}
                  </div>
                </div>
                </div>
                );
              })}
              {pausedConnections.map(conn => (
                <PausedCard key={conn.id} conn={conn} onResumed={() => loadConnections(true)} />
              ))}
              </div>
            </div>
          )}

          {/* Add Friends tab — invites you got, requests you sent, and finding new elders */}
          {tab === 'requests' && (
            <div role="tabpanel" aria-labelledby="dash-tab-requests" style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
              <h1 className="sr-only dash-title">
                {tr('Add Friends')}
              </h1>
              <SegmentedTabs segments={friendsSegments} value={friendsSeg} onChange={setFriendsSeg} label={tr('Add Friends sections')} />

              {/* New Invites — friend requests waiting for you to answer */}
              {friendsSeg === 'invites' && (loading ? (
                <div className="cards" style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
                  {[1,2].map(i => (
                    <div key={i} style={{ background: 'var(--surface)', borderRadius: '18px', height: '80px', animation: 'skeleton-pulse 1.5s ease-in-out infinite', animationDelay: `${i * 0.1}s` }} />
                  ))}
                </div>
              ) : friendsFailed && incomingRequests.length === 0 ? (
                <LoadFailed onRetry={() => loadConnections()} />
              ) : incomingRequests.length === 0 ? (
                <SegmentEmpty icon={<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="1.9" strokeLinecap="round" strokeLinejoin="round"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>}>
                  {tr("No new invites right now. When someone wants to be friends, you'll see it here.")}
                </SegmentEmpty>
              ) : (
                <div className="rows">{[...incomingRequests].sort(sortConnections).map((conn, i) => renderPendingCard(conn, i))}</div>
              ))}

              {/* Requested — friend requests you've sent, waiting on them */}
              {friendsSeg === 'requested' && (loading ? (
                <div className="cards" style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
                  {[1,2].map(i => (
                    <div key={i} style={{ background: 'var(--surface)', borderRadius: '18px', height: '80px', animation: 'skeleton-pulse 1.5s ease-in-out infinite', animationDelay: `${i * 0.1}s` }} />
                  ))}
                </div>
              ) : friendsFailed && sentRequests.length === 0 ? (
                <LoadFailed onRetry={() => loadConnections()} />
              ) : sentRequests.length === 0 ? (
                <SegmentEmpty icon={<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="1.9" strokeLinecap="round" strokeLinejoin="round"><path d="M22 12h-6l-2 3h-4l-2-3H2"/><path d="M5.45 5.11 2 12v6a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2v-6l-3.45-6.89A2 2 0 0 0 16.76 4H7.24a2 2 0 0 0-1.79 1.11z"/></svg>}>
                  {tr('You haven\'t sent any friend requests yet. Add someone from "Find Friends".')}
                </SegmentEmpty>
              ) : (
                <div className="rows">{[...sentRequests].sort(sortConnections).map((conn, i) => renderPendingCard(conn, i))}</div>
              ))}
            </div>
          )}

          {/* Browse Needs tab */}
          {tab === 'browse' && (
            <div role="tabpanel" aria-labelledby="dash-tab-browse" style={{ display: 'flex', flexDirection: 'column', gap: '18px' }}>
              <div>
                <h1 className="sr-only dash-title">{tr('Offer Help')}</h1>
                <p className="page-lead" style={{ marginBottom: 0 }}>
                  {tr('Elders nearby who could use a hand. Offer to help with one tap.')}
                </p>
              </div>

              <SegmentedTabs segments={browseSegments} value={browseSeg} onChange={setBrowseSeg} label={tr('Offer Help sections')} />

              {/* Distance + location controls only matter for the Available list */}
              {browseSeg === 'available' && <RadiusBar forHelp />}
              {browseSeg === 'available' && locationStatus === 'primer' && (
                <LocationPrimer onEnable={requestLocation} onManual={() => { setLocationStatus('denied'); loadNeeds(); loadElders(); }} />
              )}
              {browseSeg === 'available' && locationStatus === 'blocked' && (
                <LocationBlocked onRetry={requestLocation} onManual={() => setLocationStatus('denied')} />
              )}
              {browseSeg === 'available' && locationStatus === 'denied' && <LocationPrompt onResolved={onLocationResolved} />}

              {/* Available — location-aware empty state */}
              {browseSeg === 'available' && needsFailed && availableNeeds.length === 0 && <LoadFailed onRetry={() => loadNeeds()} />}
              {browseSeg !== 'available' && appliedFailed && browseList.length === 0 && <LoadFailed onRetry={loadMyApplications} />}
              {!(browseSeg === 'available' ? needsLoaded : appliedLoaded) && (
                <div aria-hidden style={{ background: 'var(--surface)', borderRadius: '18px', height: '96px', animation: 'skeleton-pulse 1.5s ease-in-out infinite' }} />
              )}
              {browseSeg === 'available' && needsLoaded && !needsFailed && availableNeeds.length === 0 && locationStatus !== 'asking' && (
                <div className="empty" style={{ background: 'var(--canvas)', borderRadius: '18px', textAlign: 'center', padding: '64px 24px', border: '1px solid var(--border)' }}>
                  <div style={{ width: '56px', height: '56px', borderRadius: '50%', background: 'var(--surface)', margin: '0 auto 16px', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                    <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                      <circle cx="11" cy="11" r="8"/><path d="m21 21-4.35-4.35"/>
                    </svg>
                  </div>
                  <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>{tr('No help nearby')}</p>
                  <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)' }}>
                    {locationStatus === 'granted'
                      ? tr('Nothing within {radiusKm} km right now. Use the radius selector above to expand your search area.', { radiusKm })
                      : tr('No open help right now. Check back soon or enable location to filter by distance.')}
                  </p>
                </div>
              )}

              {/* Applied / Completed — friendly segment empty states */}
              {browseSeg === 'applied' && appliedLoaded && !appliedFailed && appliedNeeds.length === 0 && (
                <SegmentEmpty icon={<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="1.9" strokeLinecap="round" strokeLinejoin="round"><path d="M20 6 9 17l-5-5"/></svg>}>
                  {tr('You haven\'t offered to help with anything yet. Find one under Available and tap "Offer to Help."')}
                </SegmentEmpty>
              )}
              {browseSeg === 'completed' && appliedLoaded && !appliedFailed && completedNeeds.length === 0 && (
                <SegmentEmpty icon={<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="1.9" strokeLinecap="round" strokeLinejoin="round"><path d="M22 11.08V12a10 10 0 1 1-5.93-9.14"/><path d="m9 11 3 3L22 4"/></svg>}>
                  {tr('No completed help yet. Help you gave shows up here once the elder marks it done.')}
                </SegmentEmpty>
              )}

              <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
                <div className="rows">
                {browseList.map((need, i) => (
                  <NeedCard key={need.id} need={need} index={i} applying={applying} withdrawing={withdrawing}
                    onApply={apply} onWithdraw={withdrawApplication}
                    onOpenProfile={(id) => navigate(`/user/${id}`)} />
                ))}
                </div>
              </div>
            </div>
          )}

          {/* Add Friends → Find Friends segment: elders first, then other helpers */}
          {tab === 'requests' && friendsSeg === 'find' && (
            <div style={{ display: 'flex', flexDirection: 'column', gap: '18px' }}>
              <p style={{ fontSize: '16px', color: 'var(--ink-slate)', margin: 0 }}>
                {tr('Find elders near you and send a friend request.')}
              </p>
              <RadiusBar />
              {locationStatus === 'primer' && (
                <LocationPrimer onEnable={requestLocation} onManual={() => { setLocationStatus('denied'); loadNeeds(); loadElders(); }} />
              )}
              {locationStatus === 'blocked' && (
                <LocationBlocked onRetry={requestLocation} onManual={() => setLocationStatus('denied')} />
              )}
              {locationStatus === 'denied' && <LocationPrompt onResolved={onLocationResolved} />}
              {/* Searching state — never flash a blank "nobody here" while loading (H1) */}
              {discovering && elders.length === 0 && (
                <div className="cards" style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
                  {[1,2].map(i => (
                    <div key={i} style={{ background: 'var(--surface)', borderRadius: '18px', height: '110px', animation: 'skeleton-pulse 1.5s ease-in-out infinite' }} />
                  ))}
                  <p className="looking full" style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', textAlign: 'center', margin: 0 }}>{tr('Looking for elders near you…')}</p>
                </div>
              )}

              {/* Fetch failed — be honest and give a retry (H9) */}
              {!discovering && needsPlace && (
                <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', textAlign: 'center', margin: 0 }}>
                  {tr('Share your location above to see elders near you.')}
                </p>
              )}
              {!discovering && discoverError && !needsPlace && (
                <div className="empty" style={{ background: 'var(--canvas)', borderRadius: '18px', textAlign: 'center', padding: '40px 24px', border: '1px solid var(--red-line)' }}>
                  <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>{tr("Couldn't load elders")}</p>
                  <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', marginBottom: '18px' }}>{tr('Something went wrong on our side. Please try again.')}</p>
                  <button onClick={() => loadElders()} className="btn-primary" style={{ padding: '10px 24px', fontSize: 'var(--text-sm)' }}>
                    {tr('Try Again')}
                  </button>
                </div>
              )}

              {!discovering && !discoverError && elders.length === 0 && (
                <div className="empty" style={{ background: 'var(--canvas)', borderRadius: '18px', textAlign: 'center', padding: '64px 24px', border: '1px solid var(--border)' }}>
                  <div style={{ width: '56px', height: '56px', borderRadius: '50%', background: 'var(--surface)', margin: '0 auto 16px', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                    <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                      <circle cx="12" cy="12" r="10"/><path d="M12 8v4l3 3"/>
                    </svg>
                  </div>
                  <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>
                    {locationStatus === 'granted' ? tr('No elders found nearby') : tr('No elders available right now')}
                  </p>
                  <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)' }}>
                    {locationStatus === 'granted'
                      ? tr('Try a larger radius above, or check back later.')
                      : tr('New members join often. Please check back soon.')}
                  </p>
                </div>
              )}
              <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
              <div className="rows">
              {[...elders].sort((a, b) => {
                const rank = u => connectedElderIds.has(u.userId) ? 2 : requestedElderIds.has(u.userId) ? 1 : 0;
                return rank(a) - rank(b);
              }).map((elder, i) => (
                <DiscoverCard key={elder.userId} person={elder} index={i} fallbackName={tr('Elder')}
                  tags={elder.interests || []}
                  status={statusFor(elder.userId)}
                  error={connectError[elder.userId]}
                  adding={connectingTo === elder.userId}
                  onAdd={() => addOrAccept(elder.userId)}
                  onView={() => navigate(`/user/${elder.userId}`)} />
              ))}
              </div>
              </div>

              {/* Second section: other helpers, friends who just chat. No trust
                  steps, no reviews, no phone numbers (PEER). */}
              {locationStatus !== 'primer' && (
                <section aria-labelledby="helpers-near-you" style={{ display: 'flex', flexDirection: 'column', gap: '12px', marginTop: '8px' }}>
                  <div>
                    <h2 id="helpers-near-you" style={{ fontFamily: 'var(--font-display)', fontSize: 'var(--text-md, 20px)', fontWeight: 400, color: 'var(--ink)', margin: 0 }}>
                      {tr('Helpers near you')}
                    </h2>
                    <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: '4px 0 0', lineHeight: 1.5 }}>
                      {tr('Other helpers to chat with. Friends here just chat: there are no trust steps.')}
                    </p>
                  </div>
                  {helperPeersState === 'loading' && helperPeers.length === 0 && (
                    <div style={{ background: 'var(--surface)', borderRadius: '18px', height: '96px', animation: 'skeleton-pulse 1.5s ease-in-out infinite' }} />
                  )}
                  {helperPeersState === 'error' && (
                    <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: 0 }}>{tr("Couldn't load helpers right now. Please try again soon.")}</p>
                  )}
                  {helperPeersState === 'ready' && helperPeers.length === 0 && (
                    <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: 0 }}>{tr('No other helpers nearby yet. Please check back soon.')}</p>
                  )}
                  <div className="rows">
                  {[...helperPeers].sort((a, b) => {
                    const rank = u => connectedElderIds.has(u.userId) ? 2 : requestedElderIds.has(u.userId) ? 1 : 0;
                    return rank(a) - rank(b);
                  }).map((peer, i) => (
                    <DiscoverCard key={peer.userId} person={peer} index={i} fallbackName={tr('Helper')}
                      tags={peer.skillsOffered || []}
                      status={statusFor(peer.userId)}
                      error={connectError[peer.userId]}
                      adding={connectingTo === peer.userId}
                      onAdd={() => addOrAccept(peer.userId)}
                      onView={() => navigate(`/user/${peer.userId}`)} />
                  ))}
                  </div>
                </section>
              )}
            </div>
          )}

        </div>
      </main>
    </div>
  );
}
