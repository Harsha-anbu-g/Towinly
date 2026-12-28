import { useEffect, useState, useRef } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import NavBar from '../components/NavBar';
import PersonLink from '../components/PersonLink';
import TrustJourney from '../components/TrustJourney';
import ElderFamilyUpdates from '../components/ElderFamilyUpdates';
import { applicantsLabel } from '../lib/copy';
import LeaveDialog from '../components/LeaveDialog';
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
import { listReviewsIGave, saveProfileLocation } from '../api/profile';
import * as friendsApi from '../api/connections';
import * as requestsApi from '../api/needs';
import { listFamilyConnections } from '../api/family';
import { getBoxSummary } from '../api/passon';
import { useToast } from '../context/useToast';
import SmoothInput from '../components/SmoothInput';
import { useAuth } from '../context/useAuth';
import Avatar from '../components/ui/Avatar';
import DiscoverCard, { Proof } from '../components/DiscoverCard';
import { useSeenIds } from '../lib/useSeenIds';
import { MY_BOXES } from '../components/passOnLocks';
import MyFamily from './MyFamily';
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
  // Within OPEN: urgent before normal
  if (a.status === 'OPEN' && b.status === 'OPEN') {
    const aU = a.urgency === 'URGENT' ? 0 : 1;
    const bU = b.urgency === 'URGENT' ? 0 : 1;
    return aU - bU;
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
const RATE_HELPER_TAGS = ['Punctual', 'Kind', 'Trustworthy', 'Patient', 'Helpful'];

// Status pill colors for My Requests, per the design.
const NEED_STATUS = {
  OPEN:      { get label() { return tr('Looking for Help'); }, color: 'var(--ink-slate)', bg: 'var(--chip-neutral)' },
  ASSIGNED:  { get label() { return tr('Helper Found'); },     color: 'var(--blue-deep)', bg: 'var(--blue-tint)' },
  COMPLETED: { get label() { return tr('Completed'); },        color: 'var(--green-deep)', bg: 'var(--surface-2)' },
  CANCELLED: { get label() { return tr('Cancelled'); },        color: 'var(--ink-slate)', bg: 'var(--surface-2)' },
};

// Tab icons match the design's leading glyphs.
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
  if (id === 'friends') return (
    <svg {...svgProps}>
      <path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/>
      <circle cx="9" cy="7" r="4"/>
      <line x1="19" y1="8" x2="19" y2="14"/>
      <line x1="22" y1="11" x2="16" y2="11"/>
    </svg>
  );
  if (id === 'needs' || id === 'browse') return (
    <svg {...svgProps}>
      <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/>
      <polyline points="14 2 14 8 20 8"/>
    </svg>
  );
  if (id === 'post') return (
    <svg {...svgProps}>
      <line x1="12" y1="5" x2="12" y2="19"/>
      <line x1="5" y1="12" x2="19" y2="12"/>
    </svg>
  );
  if (id === 'family') return (
    <svg {...svgProps}>
      <path d="M3 10.5 12 3l9 7.5"/>
      <path d="M5 9.5V20a1 1 0 0 0 1 1h4v-6h4v6h4a1 1 0 0 0 1-1V9.5"/>
    </svg>
  );
  return null;
}

const focusIn = (e) => { e.target.style.borderColor = 'var(--blue)'; e.target.style.boxShadow = '0 0 0 3px rgba(79,163,206,0.15)'; };
const focusOut = (e) => { e.target.style.borderColor = 'var(--border)'; e.target.style.boxShadow = 'none'; };

export default function ElderDashboard() {
  const navigate = useNavigate();
  const { toast } = useToast();
  const { user } = useAuth();
  const seenConn = useSeenIds(user?.userId, 'connections');
  const seenApplicants = useSeenIds(user?.userId, 'applicants');
  const [connections, setConnections] = useState([]);
  const [familyTransparency, setFamilyTransparency] = useState([]);
  const [myNeeds, setMyNeeds] = useState([]);
  // Which tab/section is open lives in the URL (?tab=…&hseg=…&nseg=…) so a full
  // page refresh restores the view the user was on instead of snapping back to
  // the default. replace:true keeps tab switches out of the back-button history.
  const [searchParams, setSearchParams] = useSearchParams();
  const setParam = (key, value) => setSearchParams(prev => {
    const next = new URLSearchParams(prev);
    if (value == null) next.delete(key); else next.set(key, value);
    return next;
  }, { replace: true });
  const tab = searchParams.get('tab') || 'connections';
  const wide = useWide();
  // Switching tabs resets the sub-section, so each tab opens on its own default
  // (My Helpers → Active) instead of carrying over a segment picked in another
  // tab. A refresh keeps the current section because it reloads the URL as-is
  // rather than going through this handler.
  const setTab = (next) => {
    if (next === 'post') setPostMsg('');
    setSearchParams(prev => {
      const p = new URLSearchParams(prev);
      p.set('tab', next);
      p.delete('post');
      p.delete('hseg');
      p.delete('nseg');
      p.delete('fseg');
      return p;
    }, { replace: true });
  };
  // Sub-filter segment per tab. Param absent (null) = follow the smart default
  // (the segment that needs the user's action first); a value = user picked one.
  const needsSeg = searchParams.get('nseg');
  const setNeedsSeg = (next) => setParam('nseg', next);
  const helpersSeg = searchParams.get('hseg');
  const setHelpersSeg = (next) => setParam('hseg', next);
  const friendsSeg = searchParams.get('fseg');
  const setFriendsSeg = (next) => setParam('fseg', next);
  const [needForm, setNeedForm] = useState({ title: '', description: '', category: 'COMPANIONSHIP', urgency: 'NORMAL', categoryOther: '' });
  const [posting, setPosting] = useState(false);
  const [postMsg, setPostMsg] = useState('');
  const [accepting, setAccepting] = useState(null);
  const [busyNeed, setBusyNeed] = useState(null);
  const helpersRun = useRef(0);
  const eldersRun = useRef(0);
  // showPostForm replaced by tab === 'post'
  const [endingConn, setEndingConn] = useState(null);
  const tabRow = useOpenTabInView(tab);
  const [respondingConn, setRespondingConn] = useState(null);
  const [confirmingTrust, setConfirmingTrust] = useState(null);
  const [reviewingNeed, setReviewingNeed] = useState(null);
  const [reviewingConn, setReviewingConn] = useState(null);
  const [reviewForm, setReviewForm] = useState(EMPTY_REVIEW);
  const [submittingReview, setSubmittingReview] = useState(false);
  const [reviewedNeeds, setReviewedNeeds] = useState(new Set());
  const [reviewedConns, setReviewedConns] = useState(new Set());
  const [location, setLocation] = useState(null);
  const [locationStatus, setLocationStatus] = useState('idle');
  const [loading, setLoading] = useState(true);
  const [needsLoading, setNeedsLoading] = useState(true);
  const [friendsFailed, setFriendsFailed] = useState(false);
  const [needsFailed, setNeedsFailed] = useState(false);
  const [helperQuery, setHelperQuery] = useState('');
  const [needQuery, setNeedQuery] = useState('');
  const [cancelConfirm, setCancelConfirm] = useState(null);
  const [helpers, setHelpers] = useState([]);
  // Other elders nearby, to be friends who just chat (PEER connections).
  const [elders, setElders] = useState([]);
  const [eldersState, setEldersState] = useState('idle'); // idle | loading | noplace | error | ready
  const [discovering, setDiscovering] = useState(false);
  const [discoverError, setDiscoverError] = useState(false);
  const [radiusKm, setRadiusKm] = useState(25);
  const [connectingTo, setConnectingTo] = useState(null);
  const [connectError, setConnectError] = useState({});
  // What is in her boxes, for the My boxes card. null until the real counts are
  // in, so the card is never on screen saying nothing.
  const [boxes, setBoxes] = useState(null);

  // The card is offered to exactly whoever /what-i-pass-on would let in — the
  // same test App's ElderOnly makes — so it can never open a door that bounces
  // them straight back here.
  const canPassOn = user?.role === 'ELDER' || user?.role === 'BOTH';

  async function loadConnections(silent = false) {
    if (!silent) setLoading(true);
    try { setConnections(await friendsApi.listMyConnections()); setFriendsFailed(false); } catch { setFriendsFailed(true); }
    finally { if (!silent) setLoading(false); }
    // Step 4 transparency: which of my family are connected with which helpers.
    try { setFamilyTransparency(await listFamilyConnections()); } catch { /* optional context — stay quiet */ }
  }
  async function loadNeeds(silent = false) {
    if (!silent) setNeedsLoading(true);
    try { setMyNeeds(await requestsApi.listMyHelpRequests()); setNeedsFailed(false); } catch { setNeedsFailed(true); }
    finally { if (!silent) setNeedsLoading(false); }
  }

  // A request that already has its review never asks for a second one.
  useEffect(() => {
    listReviewsIGave()
      .then(given => setReviewedNeeds(prev => new Set([...prev, ...given.map(r => r.needId).filter(Boolean)])))
      .catch(() => {});
  }, []);

  useEffect(() => {
    if (!canPassOn) return;
    let cancelled = false;
    getBoxSummary().then(summary => {
      if (!cancelled) setBoxes(summary);
    }).catch(() => { /* Keep the card hidden if counts are unavailable. */ });
    return () => { cancelled = true; };
  }, [canPassOn]);

  useEffect(() => {
    // The tab effect owns the initial read for the active list.
    if (tab !== 'connections' && tab !== 'friends') loadConnections();
    if (tab !== 'needs') loadNeeds();
    initLocation();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (tab === 'needs') loadNeeds();
    if (tab === 'connections' || tab === 'friends') loadConnections();
  }, [tab]);

  useEffect(() => {
    if (tab === 'friends') loadHelpers();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tab, radiusKm]);

  // Refetch when the window regains focus, so actions taken in another tab
  // (e.g. a helper accepting a request) show up without a manual refresh.
  // Silent: swapping the lists for a spinner on every focus would be jarring.
  useEffect(() => {
    const onFocus = () => { loadConnections(true); loadNeeds(true); };
    window.addEventListener('focus', onFocus);
    window.addEventListener('towinly:changed', onFocus);
    return () => {
      window.removeEventListener('focus', onFocus);
      window.removeEventListener('towinly:changed', onFocus);
    };
  }, []);

  // The "Post Request" button in the top nav lands here with ?post=1 — open the
  // form, then strip the flag so a refresh doesn't force it back open.
  useEffect(() => {
    if (searchParams.get('post') === '1') {
      setTab('post');
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [searchParams]);

  async function loadHelpers(loc) {
    const coords = loc ?? location;
    const run = ++helpersRun.current;
    const isLatest = () => run === helpersRun.current;
    setDiscovering(true);
    setDiscoverError(false);
    try {
      const found = await friendsApi.discoverHelpers(coords, radiusKm);
      if (isLatest()) setHelpers(found);
    } catch {
      if (isLatest()) setDiscoverError(true);
    } finally {
      if (isLatest()) setDiscovering(false);
    }
    if (isLatest()) loadElders(coords);
  }

  // The second list on Add Friends. It needs a location, so an elder who has not
  // shared one just sees a short note here instead of an error.
  async function loadElders(coords) {
    const run = ++eldersRun.current;
    setEldersState('loading');
    try {
      const found = await friendsApi.discoverElders(coords, radiusKm);
      if (run !== eldersRun.current) return;
      setElders(found);
      setEldersState('ready');
    } catch (err) {
      if (run !== eldersRun.current) return;
      setElders([]);
      setEldersState(!coords && err?.response?.status < 500 ? 'noplace' : 'error');
    }
  }

  // Say why, and bring the lists up to date so a card that is out of date goes away.
  function refused(err, fallback) {
    toast.error(err?.response?.data?.message || fallback);
    if (err?.response) { loadConnections(true); loadNeeds(true); }
  }

  async function connectToHelper(helperId) {
    setConnectingTo(helperId);
    setConnectError(prev => ({ ...prev, [helperId]: null }));
    try {
      const asked = await friendsApi.sendConnectionRequest(helperId);
      if (asked?.id) setConnections(prev => [...prev.filter(c => c.id !== asked.id), asked]);
      await loadConnections(true);
    } catch (err) {
      setConnectError(prev => ({ ...prev, [helperId]: err?.response?.data?.message || tr('Could not connect.') }));
      loadConnections(true);
    } finally { setConnectingTo(null); }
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

  // Bumble-style: don't fire the OS popup cold. If permission was already
  // granted, get location silently. If not yet decided, show our primer first
  // so the user taps "Enable location" to trigger the real popup. If blocked,
  // fall back to the type-your-town box.
  function initLocation() {
    if (!navigator.geolocation) { setLocationStatus('denied'); loadHelpers(); return; }
    if (!navigator.permissions?.query) { setLocationStatus('primer'); return; }
    navigator.permissions.query({ name: 'geolocation' }).then(p => {
      if (p.state === 'granted') requestLocation();
      else if (p.state === 'denied') { setLocationStatus('blocked'); loadHelpers(); }
      else setLocationStatus('primer');
    }).catch(() => setLocationStatus('primer'));
  }

  function requestLocation() {
    if (!navigator.geolocation) { setLocationStatus('denied'); return; }
    setLocationStatus('asking');
    navigator.geolocation.getCurrentPosition(
      pos => {
        const loc = { lat: pos.coords.latitude, lng: pos.coords.longitude };
        setLocation(loc);
        setLocationStatus('granted');
        saveProfileLocation(loc).catch(() => {});
        loadHelpers(loc);
      },
      err => {
        // err.code: 1 = PERMISSION_DENIED (blocked), 2 = POSITION_UNAVAILABLE, 3 = TIMEOUT.
        // A blocked permission is a setting the user must change — say so, don't
        // silently drop to the type-your-town box; other failures fall back to manual.
        console.warn('Geolocation failed:', err.code, err.message);
        setLocationStatus(err.code === 1 ? 'blocked' : 'denied');
        loadHelpers();
      },
      // Prefer the GPS chip and give a cold fix time before falling back
      { enableHighAccuracy: true, timeout: 15000, maximumAge: 60000 }
    );
  }

  function takeTypedPlace({ lat, lng }) {
    const coords = { lat, lng };
    setLocation(coords);
    setLocationStatus('granted');
    loadHelpers(coords);
  }

  async function respondToConnection(connId, accept) {
    setRespondingConn(connId);
    try {
      await friendsApi.respondToConnection(connId, accept);
      await loadConnections(true);
      if (accept) toast.success(tr('Connection accepted'));
    }
    catch (err) { refused(err, tr('Could not respond to request.')); }
    finally { setRespondingConn(null); }
  }

  async function confirmTrust(connId) {
    setConfirmingTrust(connId);
    try {
      await friendsApi.confirmTrust(connId);
      await loadConnections(true);
      toast.success(tr('Trust level confirmed'));
    }
    catch (err) { refused(err, tr('Could not advance trust level. Try again.')); }
    finally { setConfirmingTrust(null); }
  }

  // The form may be left while a request is still being sent.
  const formOpen = useRef(false);
  useEffect(() => {
    formOpen.current = tab === 'post';
    return () => { formOpen.current = false; };
  }, [tab]);

  const isAsking = () => [needForm.title, needForm.description, needForm.categoryOther].some(words => words.trim() !== '');

  async function postNeed(e) {
    e.preventDefault();
    // Friendly inline errors instead of the browser's transient tooltip — the
    // form scrolls inside the page, so the tooltip could point at a field that
    // is off-screen and the tap would look like it did nothing.
    const focusField = (id) => {
      const el = document.getElementById(id);
      if (el) { el.scrollIntoView({ block: 'center', behavior: 'smooth' }); el.focus({ preventScroll: true }); }
    };
    if (!needForm.title.trim()) {
      setPostMsg(tr('Please write what you need help with.'));
      focusField('need-title');
      return;
    }
    if (needForm.category === 'OTHER' && !needForm.categoryOther.trim()) {
      setPostMsg(tr('Please tell us what kind of help you need.'));
      focusField('need-category-other');
      return;
    }
    setPosting(true); setPostMsg('');
    try {
      const { categoryOther, ...rest } = needForm;
      const body = { ...rest };
      if (needForm.category === 'OTHER') {
        const detail = categoryOther.trim();
        body.description = body.description ? tr('Kind of help: {detail}\n\n{description}', { detail, description: body.description }) : tr('Kind of help: {detail}', { detail });
      }
      if (location) { body.locationLat = location.lat; body.locationLng = location.lng; }
      await requestsApi.postHelpRequest(body);
      setNeedForm({ title: '', description: '', category: 'COMPANIONSHIP', urgency: 'NORMAL', categoryOther: '' });
      await loadNeeds(true);
      if (formOpen.current) setTab('needs');
      toast.success(tr('Help posted'));
    } catch (err) {
      const why = err?.response?.data?.message || tr('Failed to post.');
      if (formOpen.current) setPostMsg(why); else toast.error(why);
    }
    finally { setPosting(false); }
  }

  async function completeNeed(needId) {
    setBusyNeed(needId);
    try {
      await requestsApi.completeRequest(needId);
      await loadNeeds(true);
      toast.success(tr('Marked as complete'));
    }
    catch (err) { refused(err, tr('Could not mark as complete. Try again.')); }
    finally { setBusyNeed(null); }
  }

  async function cancelNeed(needId) {
    setBusyNeed(needId);
    try {
      await requestsApi.deleteRequest(needId);
      await loadNeeds(true);
      toast.success(tr('Request cancelled.'));
    }
    catch (err) { refused(err, tr('Could not cancel. Try again.')); }
    finally { setBusyNeed(null); }
  }

  async function acceptHelper(needId, helperId) {
    setAccepting(`${needId}-${helperId}`);
    try {
      await requestsApi.acceptApplication(needId, helperId);
      await Promise.all([loadNeeds(true), loadConnections(true)]);
      toast.success(tr('Helper accepted'));
    }
    catch (err) { refused(err, tr('Could not accept helper. Try again.')); }
    finally { setAccepting(null); }
  }


  function toggleTag(tag) {
    setReviewForm(f => ({ ...f, tags: f.tags.includes(tag) ? f.tags.filter(t => t !== tag) : [...f.tags, tag] }));
  }

  async function submitHelperReview(conn) {
    setSubmittingReview(true);
    try {
      await friendsApi.submitReview({ revieweeId: conn.otherUserId, ...reviewForm, comment: reviewForm.comment || null });
      setReviewedConns(prev => new Set([...prev, conn.id]));
      setReviewingConn(null);
      setReviewForm(EMPTY_REVIEW);
      toast.success(tr('Review submitted. Thank you.'));
    } catch (err) { toast.error(err?.response?.data?.message || tr('Could not submit review.')); }
    finally { setSubmittingReview(false); }
  }

  async function submitReview(need) {
    const accepted = need.applications?.find(a => a.status === 'ACCEPTED');
    if (!accepted) return;
    setSubmittingReview(true);
    try {
      await friendsApi.submitReview({ revieweeId: accepted.helperId, needId: need.id, ...reviewForm });
      setReviewedNeeds(prev => new Set([...prev, need.id]));
      setReviewingNeed(null);
      setReviewForm(EMPTY_REVIEW);
      toast.success(tr('Review submitted. Thank you.'));
    } catch (err) { toast.error(err?.response?.data?.message || tr('Could not submit review.')); }
    finally { setSubmittingReview(false); }
  }

  // Family chats ride on FAMILY-type connections (a daughter's private chat is
  // a Connection too, for messaging) — they are not helper friendships, so
  // every helper-facing list on this page starts from this filtered set. PEER
  // rows are other elders, friends who just chat: they live under Messages >
  // Friends, never among helpers.
  const helperConns = connections.filter(c => c.type !== 'FAMILY' && c.type !== 'PEER');
  // Requests and the Friends / Requested badges on Add Friends cover helpers and
  // elder friends alike.
  const friendRequestConns = connections.filter(c => c.type !== 'FAMILY');
  // Only ACTIVE connections count as "Connected" — a pending request must not
  // show the Connected badge in Find Friends.
  const connectedHelperIds = new Set(friendRequestConns.filter(c => ['ACTIVE', 'PAUSED'].includes(c.status)).map(c => c.otherUserId));
  // Reviewing is the reward at the top of the trust ladder: only fully trusted
  // friends may rate each other. Finishing a request together is not a shortcut
  // past it, so the review UI on a completed request checks this too — and
  // ReviewService enforces the same rule server-side.
  const fullyTrustedHelperIds = new Set(
    helperConns.filter(c => c.status === 'ACTIVE' && c.currentTrustLevel === 'TRUSTED').map(c => c.otherUserId)
  );
  const incomingRequests = friendRequestConns.filter(c => c.status === 'PENDING' && !c.initiatedByMe);
  const sentRequests = friendRequestConns.filter(c => c.status === 'PENDING' && c.initiatedByMe);
  const requestedHelperIds = new Set(sentRequests.map(c => c.otherUserId));
  const inviteFrom = id => incomingRequests.find(c => c.otherUserId === id);
  const friendsUnknown = friendsFailed && connections.length === 0;
  const addOrAccept = id => {
    if (friendsUnknown) {
      toast.error(tr("We couldn't load this right now. Please check your connection and try again."));
      return loadConnections();
    }
    const invite = inviteFrom(id);
    return invite ? respondToConnection(invite.id, true) : connectToHelper(id);
  };
  const statusFor = id => connectedHelperIds.has(id) ? 'connected'
    : inviteFrom(id) ? 'invited'
    : requestedHelperIds.has(id) ? 'requested'
    : null;

  const connTokens = helperConns.filter(c => c.status === 'ACTIVE').map(c => `${c.id}:${c.status}`);
  const applicantTokens = myNeeds.flatMap(n => (n.applications || []).map(a => `${n.id}:${a.helperId}`));
  const connBadge = seenConn.unseenCount(connTokens);
  const requestsBadge = seenApplicants.unseenCount(applicantTokens);
  const friendsBadge = incomingRequests.length;

  useEffect(() => {
    if (tab === 'connections') seenConn.markSeen(connTokens);
    if (tab === 'needs') seenApplicants.markSeen(applicantTokens);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tab, connections, myNeeds]);

  const tabs = [
    ['connections', tr('My Helpers'), connBadge],
    ['needs', tr('Posted Help'), requestsBadge],
    ['friends', tr('Add Friends'), friendsBadge],
  ];

  // ── My Helpers — classify connections by trust state ──
  const friendships = helperConns.filter(c => c.status === 'ACTIVE' || c.status === 'PAUSED');
  const helperCounts = {
    active:   friendships.filter(c => c.currentTrustLevel === 'TRUSTED').length,
    building: friendships.filter(c => c.currentTrustLevel !== 'TRUSTED').length,
  };
  const helpersDefault = 'building';
  const activeHelpersSeg = helpersSeg ?? helpersDefault;
  const helperSegments = [
    { id: 'building', label: tr('Building Trust'),  count: helperCounts.building },
    { id: 'active',   label: tr('Trusted Helpers'), count: helperCounts.active },
  ];
  const inSegment = filterByQuery(
    friendships
      .filter(c => (c.currentTrustLevel === 'TRUSTED') === (activeHelpersSeg === 'active'))
      .sort(sortConnections),
    helperQuery,
    c => [c.otherUserName],
  );
  const visibleConnections = inSegment.filter(c => c.status === 'ACTIVE');
  const pausedConnections = inSegment.filter(c => c.status === 'PAUSED');
  const helpersEmptyText = {
    active:   tr('No fully trusted helpers yet. As your trust grows with a helper, they\'ll appear here.'),
    building: tr('No connections in progress. Connect with a helper to start building trust together.'),
  }[activeHelpersSeg];

  // ── Add Friends hub ──
  const friendsDefault = 'find';
  const activeFriendsSeg = friendsSeg ?? friendsDefault;
  const friendsSegments = [
    { id: 'find',      label: tr('Find Friends') },
    { id: 'invites',   label: tr('New Invites'),       count: incomingRequests.length, notify: true },
    { id: 'requested', label: tr('Requested'),          count: sentRequests.length },
  ];

  function renderPendingCard(conn, i) {
    const isIncoming = !conn.initiatedByMe;
    const name = conn.otherUserName || tr('User');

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

  // ── My Help (was My Requests) — classify needs by status ──
  const needCounts = {
    OPEN:      myNeeds.filter(n => n.status === 'OPEN').length,
    ASSIGNED:  myNeeds.filter(n => n.status === 'ASSIGNED').length,
    COMPLETED: myNeeds.filter(n => n.status === 'COMPLETED').length,
  };
  const needsDefault = needCounts.OPEN > 0 ? 'OPEN' : needCounts.ASSIGNED > 0 ? 'ASSIGNED' : 'COMPLETED';
  const activeNeedsSeg = needsSeg ?? needsDefault;
  const needsSegments = [
    { id: 'OPEN',      label: tr('Looking for Help'), count: needCounts.OPEN, notify: true },
    { id: 'ASSIGNED',  label: tr('In Progress'),      count: needCounts.ASSIGNED },
    { id: 'COMPLETED', label: tr('Completed'),        count: needCounts.COMPLETED },
  ];
  const visibleNeeds = filterByQuery(
    [...myNeeds].filter(n => n.status === activeNeedsSeg).sort(sortNeeds),
    needQuery,
    n => [n.title, ...(n.applications || []).map(a => a.helperName)],
  );
  const needsEmptyText = {
    OPEN:      tr('No open help right now. Post help and helpers nearby will offer to assist.'),
    ASSIGNED:  tr('Nothing in progress yet. Once you choose a helper, the help shows here to mark complete.'),
    COMPLETED: tr('No finished help yet. Completed help shows here so you can leave a review.'),
  }[activeNeedsSeg];

  const tabBar = (
    <div className="dash-tab-wrap">
      <div ref={tabRow} className="dash-tab-scroll" role="tablist" aria-orientation={wide ? 'vertical' : undefined} aria-label={tr('Dashboard sections')}>
        {tabs.map(([id, label, badge], index) => {
          const active = tab === id;
          const focusable = active || (index === 0 && !tabs.some(([tid]) => tid === tab));
          return (
            <button key={id} onClick={() => setTab(id)}
              role="tab"
              id={`dash-tab-${id}`}
              aria-selected={active}
              tabIndex={focusable ? 0 : -1}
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
      {(wide || tab !== 'post') && (
        <button type="button" className={tab === 'post' ? 'side-link dash-ask' : 'btn-primary dash-ask'}
          aria-current={tab === 'post' ? 'page' : undefined} onClick={() => setTab('post')}>
          <TabIcon id="post" />
          {tr('Ask Help')}
        </button>
      )}
    </div>
  );

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)', fontFamily: "-apple-system, 'SF Pro Text', system-ui, sans-serif" }}>
      <NavBar tabs={tabBar} />

      <main className="dash-content">
        <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
          {/* My Helpers tab (landing) */}
          {tab === 'connections' && (
            <div role="tabpanel" aria-labelledby="dash-tab-connections" style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
              <h1 className="sr-only dash-title">
                {tr('My Helpers')}
              </h1>
              {loading && (
                <div className="cards" style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
                  {[1,2].map(i => (
                    <div key={i} style={{ background: 'var(--surface)', borderRadius: '18px', height: '80px', animation: 'skeleton-pulse 1.5s ease-in-out infinite' }} />
                  ))}
                </div>
              )}
              {!loading && friendsFailed && friendships.length === 0 && <LoadFailed onRetry={() => loadConnections()} />}
              {!loading && !friendsFailed && friendships.length === 0 && (
                <div className="empty" style={{ background: 'var(--canvas)', borderRadius: '18px', textAlign: 'center', padding: '48px 24px', border: '1px solid var(--border)' }}>
                  <div style={{ width: '48px', height: '48px', borderRadius: '14px', background: 'var(--surface)', border: '1px solid var(--blue-soft)', display: 'flex', alignItems: 'center', justifyContent: 'center', margin: '0 auto 16px' }}>
                    <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>
                  </div>
                  <p style={{ fontSize: '17px', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>{tr('No helpers yet')}</p>
                  <p style={{ fontSize: '16px', color: 'var(--ink-slate)', marginBottom: '20px' }}>{tr("Helpers in your area will send you connection requests. You'll see them here.")}</p>
                  <button onClick={() => setTab('friends')} style={{ minHeight: '44px', padding: '0 24px', background: 'var(--blue-wash)', color: 'var(--blue-deep)', border: '1px solid var(--blue-soft)', borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: 'inherit', cursor: 'pointer' }}>
                    {tr('Add Friends')}
                  </button>
                </div>
              )}
              {!loading && friendships.length > 0 && (
                <div className="list-bar">
                  <SegmentedTabs segments={helperSegments} value={activeHelpersSeg} onChange={setHelpersSeg} label={tr('My Helpers sections')} />
                  <ListSearch value={helperQuery} onChange={setHelperQuery} />
                </div>
              )}
              {!loading && friendships.length > 0 && inSegment.length === 0 && helperQuery.trim() && <SearchMiss query={helperQuery} />}
              {!loading && friendships.length > 0 && inSegment.length === 0 && !helperQuery.trim() && (
                <SegmentEmpty icon={<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="1.9" strokeLinecap="round" strokeLinejoin="round"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>}>
                  {helpersEmptyText}
                </SegmentEmpty>
              )}
              <div className="rows">
              {!loading && visibleConnections.map((conn, i) => {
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
                          <button type="button" onClick={() => navigate(`/user/${conn.otherUserId}`)} style={{ background: 'none', border: 'none', padding: 0, cursor: 'pointer', textAlign: 'left', fontFamily: 'var(--font-display)', fontWeight: 400, fontSize: 'var(--text-lg)', letterSpacing: '-0.02em', color: 'var(--ink)', margin: 0, minHeight: '44px' }}>{conn.otherUserName || tr('User')}</button>
                          {conn.otherUserAge != null && (
                            <span style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', fontWeight: 500 }}>{tr('Age {otherUserAge}', { otherUserAge: conn.otherUserAge })}</span>
                          )}
                          {conn.currentTrustLevel !== 'TRUSTED' && (
                            <span className="help-reason">{helpReason(conn, needsLoading || needsFailed ? null : myNeeds)}</span>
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
                      <span style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', flex: 1, minWidth: '160px' }}>{conn.otherUserName ? tr('End your connection with {name}?', { name: conn.otherUserName }) : tr('End your connection with this helper?')}</span>
                      <button onClick={() => { setEndingConn(null); endConnection(conn.id); }} style={{ height: '44px', padding: '0 16px', background: 'var(--red-deep)', color: '#fff', border: 'none', borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600, cursor: 'pointer', fontFamily: 'inherit' }}>{tr('Yes, end')}</button>
                      <button autoFocus onClick={() => closeAndFocus(() => setEndingConn(null), `end-${conn.id}`)} style={{ height: '44px', padding: '0 16px', background: 'var(--canvas)', color: 'var(--ink-slate)', border: '1px solid var(--border)', borderRadius: '9999px', fontSize: 'var(--text-sm)', cursor: 'pointer', fontFamily: 'inherit' }}>{tr('Keep')}</button>
                    </div>
                    )}

                  {/* Review form for helper — right under the action bar, so it
                      opens next to the Review button that toggles it (same order
                      as the helper's page). */}
                  {reviewingConn === conn.id && (
                    <div style={{ marginTop: '14px', padding: '16px', background: 'var(--surface-pearl)', borderRadius: '12px', border: '1px solid var(--border)' }}>
                      <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: '12px' }}>{conn.otherUserName ? tr('Rate {name}', { name: conn.otherUserName }) : tr('Rate this helper')}</p>
                      <div style={{ marginBottom: '12px' }}>
                        <StarPicker value={reviewForm.rating} onChange={r => setReviewForm(f => ({...f, rating: r}))} />
                      </div>
                      <div style={{ display: 'flex', flexWrap: 'wrap', gap: '6px', marginBottom: '12px' }}>
                        {RATE_HELPER_TAGS.map(tag => (
                          <button key={tag} type="button" aria-pressed={reviewForm.tags.includes(tag)} onClick={() => toggleTag(tag)} style={{
                            fontSize: 'var(--text-xs)', padding: '4px 14px', minHeight: '44px', borderRadius: '9999px', cursor: 'pointer',
                            border: '1px solid', transition: 'background-color 0.15s ease-out, color 0.15s ease-out, border-color 0.15s ease-out',
                            borderColor: reviewForm.tags.includes(tag) ? 'var(--action-fill)' : 'var(--border)',
                            background: reviewForm.tags.includes(tag) ? 'var(--action-fill)' : 'var(--canvas)',
                            color: reviewForm.tags.includes(tag) ? 'var(--action-ink)' : 'var(--ink-slate)',
                          }}>{tr(tag)}</button>
                        ))}
                      </div>
                      <textarea value={reviewForm.comment} onChange={e => setReviewForm(f => ({...f, comment: e.target.value}))}
                        aria-label={tr('Share your experience (optional)')} placeholder={tr('Share your experience (optional)')} rows={2}
                        style={{ width: '100%', padding: '10px', borderRadius: '10px', border: '1px solid var(--border)', fontSize: 'var(--text-sm)', resize: 'none', boxSizing: 'border-box', marginBottom: '10px' }} />
                      <div className="btn-row" style={{ display: 'flex', gap: '8px' }}>
                        <button onClick={() => submitHelperReview(conn)} disabled={submittingReview} className="btn-confirm" style={{ flex: 1, padding: '10px' }}>
                          {submittingReview ? tr('Submitting…') : tr('Submit Review')}
                        </button>
                        <button onClick={() => setReviewingConn(null)} className="btn-ghost" style={{ padding: '10px 16px' }}>{tr('Cancel')}</button>
                      </div>
                    </div>
                  )}
                  </div>

                  <div className="wide-b">
                  {/* Trust Journey */}
                  {(
                    <TrustJourney
                      currentTrustLevel={conn.currentTrustLevel}
                      confirmedByMe={conn.confirmedByMe}
                      confirmedByOther={conn.confirmedByOther}
                      otherUserName={conn.otherUserName || 'them'}
                      isElder={true}
                      onConfirm={() => confirmTrust(conn.id)}
                      confirming={confirmingTrust === conn.id}
                    />
                  )}


                  {/* Step 4 transparency: nothing about you happens out of your sight —
                      you always see which of your family connected with this helper.
                      The lines sit inside the family section, under one hairline. */}
                  {(() => {
                    const lines = familyTransparency.filter(t => t.helperUserId === conn.otherUserId);
                    const familyLines = lines.length === 0 ? null : (
                      <ul style={{ listStyle: 'none', margin: 0, padding: 0, display: 'flex', flexDirection: 'column', gap: '4px' }}>
                        {lines.map((t, li) => (
                          <li key={li} style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', lineHeight: 1.5 }}>
                            {t.inherited
                              ? tr('Your {relationship} {familyName} can message {helperName} through your shared trust.', { relationship: (t.relationship || tr('family member')).toLowerCase(), familyName: t.familyMemberName, helperName: t.helperName })
                              : tr('Your {relationship} {familyName} and {helperName} are talking.', { relationship: (t.relationship || tr('family member')).toLowerCase(), familyName: t.familyMemberName, helperName: t.helperName })}
                          </li>
                        ))}
                      </ul>
                    );
                    return <ElderFamilyUpdates conn={conn} familyLines={familyLines} />;
                  })()}
                  </div>
                </div>
                </div>
                );
              })}

              {!loading && pausedConnections.map(conn => (
                <PausedCard key={conn.id} conn={conn} onResumed={() => loadConnections(true)} />
              ))}
              </div>

              {/* My boxes — the way in to "What I pass on".
                  A card, and deliberately not a sixth tab: below 640px the strip
                  above is a two-column grid whose icons are written out one by
                  one, so a new tab there would arrive with no icon at all.
                  Held back until the real counts are in, and the link is a quiet
                  outline — the filled blue on this screen belongs to asking for
                  help, not to reading her own page. */}
              {canPassOn && boxes && (
                <div className="boxes" style={{
                  background: 'var(--canvas)', borderRadius: '18px', padding: '22px',
                  border: '1px solid var(--border)',
                }}>
                  <h2 style={{
                    fontFamily: 'var(--font-display)', fontWeight: 400, fontSize: 'var(--text-lg)',
                    letterSpacing: '-0.02em', color: 'var(--ink)', margin: 0,
                  }}>
                    {MY_BOXES.title}
                  </h2>
                  <p style={{ fontSize: '18px', color: 'var(--ink-slate)', lineHeight: 1.55, margin: '8px 0 0' }}>
                    {MY_BOXES.lead}
                  </p>
                  <p style={{ fontSize: '18px', color: 'var(--ink-slate-dark)', lineHeight: 1.5, margin: '10px 0 0' }}>
                    {MY_BOXES.summary(boxes)}
                  </p>
                  <Link to="/what-i-pass-on" style={{
                    display: 'inline-flex', alignItems: 'center', gap: '8px',
                    minHeight: '44px', padding: '0 20px', marginTop: '16px',
                    background: 'var(--canvas)', color: 'var(--ink-slate)',
                    border: '1px solid var(--border)', borderRadius: '9999px',
                    fontSize: '18px', fontWeight: 600, textDecoration: 'none',
                  }}>
                    {MY_BOXES.open}
                    <svg aria-hidden width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round"><polyline points="9 18 15 12 9 6"/></svg>
                  </Link>
                </div>
              )}
            </div>
          )}

          {/* My Family tab — a real panel like its neighbors, so the tab bar
              stays put instead of jumping to another page (user call 2026-07-26,
              reverses the 2026-07-19 doorway). /family still serves direct links. */}
          {tab === 'family' && (
            <div role="tabpanel" aria-labelledby="dash-tab-family">
              <MyFamily embedded />
            </div>
          )}

          {/* Add Friends tab */}
          {tab === 'friends' && (
            <div role="tabpanel" aria-labelledby="dash-tab-friends" style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
              <h1 className="sr-only dash-title">
                {tr('Add Friends')}
              </h1>
              <SegmentedTabs segments={friendsSegments} value={activeFriendsSeg} onChange={setFriendsSeg} label={tr('Add Friends sections')} />

              {/* New Invites */}
              {activeFriendsSeg === 'invites' && (
                <>
                  {!loading && friendsFailed && <LoadFailed onRetry={() => loadConnections()} />}
                  {!loading && !friendsFailed && incomingRequests.length === 0 && (
                    <SegmentEmpty icon={<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="1.9" strokeLinecap="round" strokeLinejoin="round"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>}>
                      {tr("No new invites right now. When someone sends you a friend request, it'll show up here.")}
                    </SegmentEmpty>
                  )}
                  <div className="rows">{incomingRequests.map((conn, i) => renderPendingCard(conn, i))}</div>
                </>
              )}

              {/* Requested */}
              {activeFriendsSeg === 'requested' && (
                <>
                  {!loading && friendsFailed && <LoadFailed onRetry={() => loadConnections()} />}
                  {!loading && !friendsFailed && sentRequests.length === 0 && (
                    <SegmentEmpty icon={<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="1.9" strokeLinecap="round" strokeLinejoin="round"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>}>
                      {tr('No pending requests. Go to Find Friends to send friend requests.')}
                    </SegmentEmpty>
                  )}
                  <div className="rows">{sentRequests.map((conn, i) => renderPendingCard(conn, i))}</div>
                </>
              )}

              {/* Find Friends: helpers first, then other elders */}
              {activeFriendsSeg === 'find' && (
                <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
                  {/* Radius bar */}
                  {locationStatus !== 'primer' && <div className="near-bar" style={{ background: 'var(--canvas)', borderRadius: '14px', padding: '12px 16px', display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '12px', border: '1px solid var(--border)', flexWrap: 'wrap' }}>
                    <span style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: 'var(--text-sm)', color: 'var(--ink-slate-dark)' }}>
                      <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round"><path d="M21 10c0 7-9 13-9 13s-9-6-9-13a9 9 0 0 1 18 0z"/><circle cx="12" cy="10" r="3"/></svg>
                      {locationStatus === 'asking' && tr('Getting your location…')}
                      {locationStatus === 'granted' && tr('Showing helpers within {radiusKm} km of you', { radiusKm })}
                      {locationStatus === 'denied' && (eldersState === 'ready'
                        ? tr('Location off. Showing people near your saved town.')
                        : tr('Location unavailable, showing all helpers'))}
                      {locationStatus === 'blocked' && tr('Location is turned off for this site')}
                      {locationStatus === 'idle' && tr('Detecting location…')}
                    </span>
                    {locationStatus === 'granted' && (
                      <select value={radiusKm} onChange={e => setRadiusKm(Number(e.target.value))}
                        aria-label={tr('Search distance in kilometres')}
                        style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--blue-deep)', background: 'var(--canvas)', border: '1px solid var(--blue-soft)', borderRadius: '9999px', padding: '6px 12px', cursor: 'pointer' }}>
                        {[5, 10, 25, 50, 100].map(v => <option key={v} value={v}>{tr('{v} km', { v })}</option>)}
                      </select>
                    )}
                  </div>}

                  {locationStatus === 'primer' && (
                    <LocationPrimer
                      onEnable={requestLocation}
                      onManual={() => { setLocationStatus('denied'); loadHelpers(); }}
                    />
                  )}
                  {locationStatus === 'blocked' && (
                    <LocationBlocked onRetry={requestLocation} onManual={() => setLocationStatus('denied')} />
                  )}
                  {locationStatus === 'denied' && (
                    <LocationPrompt onResolved={takeTypedPlace} />
                  )}

                  {discovering && helpers.length === 0 && (
                    <div className="cards" style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
                      {[1,2].map(i => (
                        <div key={i} style={{ background: 'var(--surface)', borderRadius: '18px', height: '110px', animation: 'skeleton-pulse 1.5s ease-in-out infinite' }} />
                      ))}
                      <p className="looking full" style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', textAlign: 'center', margin: 0 }}>{tr('Looking for helpers near you…')}</p>
                    </div>
                  )}
                  {!discovering && discoverError && (
                    <div className="empty" style={{ background: 'var(--canvas)', borderRadius: '18px', border: '1px solid var(--red-line)', padding: '40px 24px', textAlign: 'center' }}>
                      <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>{tr("Couldn't load helpers")}</p>
                      <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', marginBottom: '18px' }}>{tr('Something went wrong on our side. Please try again.')}</p>
                      <button onClick={() => loadHelpers()} className="btn-primary" style={{ padding: '10px 24px', fontSize: 'var(--text-sm)' }}>{tr('Try Again')}</button>
                    </div>
                  )}
                  {!discovering && !discoverError && helpers.length === 0 && locationStatus !== 'primer' && (
                    <div className="empty" style={{ background: 'var(--canvas)', borderRadius: '18px', border: '1px solid var(--border)', padding: '48px 24px', textAlign: 'center' }}>
                      <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>
                        {locationStatus === 'granted' ? tr('No helpers found nearby') : tr('No helpers available right now')}
                      </p>
                      <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)' }}>
                        {locationStatus === 'granted' ? tr('Try a larger radius above, or check back later.') : tr('New helpers join often. Please check back soon.')}
                      </p>
                    </div>
                  )}

                  <div className="rows">
                  {[...helpers].sort((a, b) => {
                    const rank = u => connectedHelperIds.has(u.userId) ? 2 : requestedHelperIds.has(u.userId) ? 1 : 0;
                    return rank(a) - rank(b);
                  }).map((helper, i) => (
                    <DiscoverCard key={helper.userId} person={helper} index={i} fallbackName={tr('Helper')}
                      tags={helper.skillsOffered || []}
                      status={statusFor(helper.userId)}
                      error={connectError[helper.userId]}
                      adding={connectingTo === helper.userId}
                      onAdd={() => addOrAccept(helper.userId)}
                      onView={() => navigate(`/user/${helper.userId}`)} />
                  ))}
                  </div>

                  {/* Second section: other elders, friends who just chat. No trust
                      steps, no help requests, no phone numbers (PEER). */}
                  {locationStatus !== 'primer' && (
                    <section aria-labelledby="elders-near-you" style={{ display: 'flex', flexDirection: 'column', gap: '12px', marginTop: '16px' }}>
                      <div>
                        <h2 id="elders-near-you" style={{ fontFamily: 'var(--font-display)', fontSize: 'var(--text-md, 20px)', fontWeight: 400, color: 'var(--ink)', margin: 0 }}>
                          {tr('Elders near you')}
                        </h2>
                        <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: '4px 0 0', lineHeight: 1.5 }}>
                          {tr('Other elders to chat with. Friends here just chat: there are no trust steps.')}
                        </p>
                      </div>
                      {eldersState === 'loading' && elders.length === 0 && (
                        <div style={{ background: 'var(--surface)', borderRadius: '18px', height: '96px', animation: 'skeleton-pulse 1.5s ease-in-out infinite' }} />
                      )}
                      {eldersState === 'error' && <LoadFailed onRetry={() => loadElders(location)} />}
                      {eldersState === 'noplace' && (
                        <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: 0 }}>
                          {tr('Share your location above to see elders near you.')}
                        </p>
                      )}
                      {eldersState === 'ready' && elders.length === 0 && (
                        <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: 0 }}>
                          {tr('No other elders nearby yet. Please check back soon.')}
                        </p>
                      )}
                      <div className="rows">
                      {[...elders].sort((a, b) => {
                        const rank = u => connectedHelperIds.has(u.userId) ? 2 : requestedHelperIds.has(u.userId) ? 1 : 0;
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
                    </section>
                  )}
                </div>
              )}
            </div>
          )}

          {/* My Help tab */}
          {tab === 'needs' && (
            <div role="tabpanel" aria-labelledby="dash-tab-needs" style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
              <h1 className="sr-only dash-title">{tr('Posted Help')}</h1>
              {needsLoading && (
                <div className="cards" style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
                  {[1,2].map(i => (
                    <div key={i} style={{ background: 'var(--surface)', borderRadius: '18px', height: '80px', animation: 'skeleton-pulse 1.5s ease-in-out infinite' }} />
                  ))}
                </div>
              )}
              {!needsLoading && needsFailed && myNeeds.length === 0 && <LoadFailed onRetry={() => loadNeeds()} />}
              {!needsLoading && !needsFailed && myNeeds.length === 0 && (
                <div className="empty" style={{ background: 'var(--canvas)', borderRadius: '18px', textAlign: 'center', padding: '48px 24px', border: '1px solid var(--border)' }}>
                  <div style={{ width: '48px', height: '48px', borderRadius: '14px', background: 'var(--surface)', border: '1px solid var(--blue-soft)', display: 'flex', alignItems: 'center', justifyContent: 'center', margin: '0 auto 16px' }}>
                    <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><polyline points="14 2 14 8 20 8"/><line x1="16" y1="13" x2="8" y2="13"/><line x1="16" y1="17" x2="8" y2="17"/><line x1="10" y1="9" x2="8" y2="9"/></svg>
                  </div>
                  <p style={{ fontSize: '17px', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>{tr('No help posted yet')}</p>
                  <p style={{ fontSize: '16px', color: 'var(--ink-slate)', marginBottom: '20px' }}>{tr('Post help and helpers near you will offer to assist. It only takes a minute.')}</p>
                  <button onClick={() => setTab('post')} className="btn-primary" style={{ padding: '10px 24px', fontSize: 'var(--text-sm)' }}>
                    {tr('Ask Help')}
                  </button>
                </div>
              )}
              {!needsLoading && myNeeds.length > 0 && (
                <div className="list-bar">
                  <SegmentedTabs segments={needsSegments} value={activeNeedsSeg} onChange={setNeedsSeg} label={tr('Posted Help sections')} />
                  <ListSearch value={needQuery} onChange={setNeedQuery} />
                </div>
              )}
              {!needsLoading && myNeeds.length > 0 && visibleNeeds.length === 0 && needQuery.trim() && <SearchMiss query={needQuery} />}
              {!needsLoading && myNeeds.length > 0 && visibleNeeds.length === 0 && !needQuery.trim() && (
                <SegmentEmpty icon={<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="1.9" strokeLinecap="round" strokeLinejoin="round"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><polyline points="14 2 14 8 20 8"/></svg>}>
                  {needsEmptyText}
                </SegmentEmpty>
              )}
              <div className="rows">
              {!needsLoading && visibleNeeds.map((need, i) => {
                const ns = NEED_STATUS[need.status] || NEED_STATUS.OPEN;
                const acceptedApp = need.applications?.find(a => a.status === 'ACCEPTED');
                return (
                <div key={need.id} className="need" style={{
                  background: 'var(--canvas)', borderRadius: '18px', padding: '20px',
                  border: '1px solid var(--border)',
                  animation: `fadeSlideUp 0.24s cubic-bezier(0.16, 1, 0.3, 1) ${i * 0.06}s both`,
                }}>
                  <div style={{ display: 'flex', alignItems: 'flex-start', justifyContent: 'space-between', gap: '12px' }}>
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <p style={{ fontFamily: 'var(--font-display)', fontWeight: 400, fontSize: 'var(--text-base)', letterSpacing: '-0.01em', color: 'var(--ink)', margin: 0, lineHeight: 1.3 }}>{need.title}</p>
                      {need.description && <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate-dark)', margin: '10px 0 0', lineHeight: 1.5, whiteSpace: 'pre-line' }}>{need.description}</p>}
                      <div style={{ display: 'flex', gap: '6px', marginTop: '12px', flexWrap: 'wrap' }}>
                        <span style={{ fontSize: 'var(--text-xs)', fontWeight: 600, background: 'var(--surface-2)', color: 'var(--ink-slate)', padding: '4px 11px', borderRadius: '9999px' }}>{catLabel(need.category)}</span>
                        {need.urgency === 'URGENT' && (
                          <span style={{ fontSize: 'var(--text-xs)', fontWeight: 600, background: 'var(--surface-2)', color: 'var(--ink-slate-dark)', padding: '4px 11px', borderRadius: '9999px', display: 'inline-flex', alignItems: 'center', gap: '6px' }}>
                            <span style={{ width: '6px', height: '6px', borderRadius: '50%', background: 'var(--red)' }} />{tr('Urgent')}
                          </span>
                        )}
                      </div>
                      {/* Written by a family member for them — said plainly on their
                          own screen too, so a request they don't remember writing
                          never looks like it appeared out of nowhere. */}
                      {need.actedByName && (
                        <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--gold-deep)', margin: '10px 0 0', lineHeight: 1.4 }}>
                          {tr('Asked by {actedByName}, for you', { actedByName: need.actedByName })}
                        </p>
                      )}
                    </div>
                    <span className="need-tag" style={{ fontSize: '13px', fontWeight: 600, color: ns.color, background: ns.bg, padding: '5px 11px', borderRadius: '9999px', whiteSpace: 'nowrap', flexShrink: 0 }}>{ns.label}</span>
                  </div>

                  {need.status === 'OPEN' && need.applications?.length > 0 && (
                    <div style={{ borderTop: '1px solid var(--hairline)', marginTop: '14px', paddingTop: '14px' }}>
                      <p style={{ fontSize: 'var(--text-xs)', fontWeight: 600, color: 'var(--ink-slate)', margin: '0 0 10px' }}>
                        {applicantsLabel(need.applications.length)}
                      </p>
                      <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                        {need.applications.map(app => (
                          <div key={app.helperId} className="card-actions need-app" style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'space-between', gap: '12px', background: 'var(--surface-pearl)', border: '1px solid var(--border)', borderRadius: '12px', padding: '10px 14px' }}>
                            <button type="button" onClick={() => navigate(`/user/${app.helperId}`)}
                              style={{ display: 'flex', alignItems: 'center', gap: '10px', minWidth: 0, flex: '1 1 150px', minHeight: '44px', background: 'none', border: 'none', padding: 0, fontFamily: 'inherit', textAlign: 'left', cursor: 'pointer' }}>
                              <Spoken words={tr("View {helperName}'s profile", { helperName: app.helperName })}>
                                <Avatar name={app.helperName} photoUrl={app.helperPhotoUrl} size={36} />
                                <div style={{ minWidth: 0 }}>
                                  <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--blue-deep)', margin: 0, display: 'inline-flex', alignItems: 'center', gap: '4px' }}>
                                    {app.helperName}
                                    <svg aria-hidden width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round"><polyline points="9 18 15 12 9 6"/></svg>
                                  </p>
                                  {app.memberSinceYear !== undefined && <Proof person={app} />}
                                  {app.message && <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: '4px 0 0' }}>{app.message}</p>}
                                </div>
                              </Spoken>
                            </button>
                            <button className="do" onClick={() => acceptHelper(need.id, app.helperId)} disabled={accepting === `${need.id}-${app.helperId}`}
                              style={{ minHeight: '44px', padding: '0 20px', background: 'var(--blue-wash)', color: 'var(--blue-deep)', border: '1px solid var(--blue-soft)', borderRadius: '9999px', fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: 'inherit', cursor: 'pointer', flexShrink: 0 }}>
                              <Spoken words={tr('Accept {name}', { name: app.helperName })}>
                                {accepting === `${need.id}-${app.helperId}` ? tr('Accepting…') : tr('Accept')}
                              </Spoken>
                            </button>
                          </div>
                        ))}
                      </div>
                    </div>
                  )}
                  {need.status === 'OPEN' && (
                    <div style={{ borderTop: '1px solid var(--hairline)', marginTop: '12px', paddingTop: '12px' }}>
                      {cancelConfirm === need.id ? (
                        <div className="card-actions" style={{ display: 'flex', alignItems: 'center', gap: '16px', borderTop: '1px solid var(--red-line-soft)', paddingTop: '10px', marginTop: '0', background: 'var(--red-tint)', borderRadius: '10px', padding: '10px 12px' }}>
                          <span style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', flex: 1 }}>{tr('Cancel this request?')}</span>
                          <button onClick={() => { cancelNeed(need.id); setCancelConfirm(null); }} style={{ fontSize: 'var(--text-xs)', fontWeight: 600, color: 'var(--canvas)', background: 'var(--ink-slate)', border: 'none', borderRadius: '9999px', padding: '0 18px', minHeight: '44px', cursor: 'pointer' }}>{tr('Yes, cancel')}</button>
                          <button autoFocus onClick={() => closeAndFocus(() => setCancelConfirm(null), `cancel-${need.id}`)} style={{ fontSize: 'var(--text-xs)', color: 'var(--ink-slate)', background: 'none', border: '1px solid var(--border)', borderRadius: '9999px', padding: '0 18px', minHeight: '44px', cursor: 'pointer' }}>{tr('Keep')}</button>
                        </div>
                      ) : (
                        <div className="card-actions" style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                          <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-4)', margin: 0 }}>{need.applications?.length ? '' : tr('No applicants yet')}</p>
                          <button className="do" id={`cancel-${need.id}`} onClick={() => setCancelConfirm(need.id)} disabled={busyNeed === need.id} style={{ fontSize: 'var(--text-xs)', color: 'var(--ink-slate)', background: 'none', border: '1px solid var(--red-line)', borderRadius: '9999px', padding: '0 18px', minHeight: '44px', cursor: 'pointer' }}>
                            {tr('Cancel')}
                          </button>
                        </div>
                      )}
                    </div>
                  )}
                  {need.status === 'ASSIGNED' && (
                    <div style={{ borderTop: '1px solid var(--hairline)', marginTop: '14px', paddingTop: '14px', display: 'flex', alignItems: 'center', gap: '12px', flexWrap: 'wrap' }}>
                      {acceptedApp && (
                        <button type="button" onClick={() => navigate(`/user/${acceptedApp.helperId}`)}
                          style={{ display: 'flex', alignItems: 'center', gap: '8px', flex: 1, minWidth: '180px', minHeight: '44px', background: 'none', border: 'none', padding: 0, fontFamily: 'inherit', textAlign: 'left', cursor: 'pointer' }}>
                          <Spoken words={tr("View {helperName}'s profile", { helperName: acceptedApp.helperName })}>
                            <Avatar name={acceptedApp.helperName} photoUrl={acceptedApp.helperPhotoUrl} size={34} />
                            <span style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate-dark)' }}><strong style={{ color: 'var(--blue-deep)' }}>{acceptedApp.helperName}</strong>{' '}{tr('is helping you')}</span>
                          </Spoken>
                        </button>
                      )}
                      <button className="do" onClick={() => completeNeed(need.id)} disabled={busyNeed === need.id}
                        style={{ height: '42px', padding: '0 22px', background: 'var(--blue-wash)', color: 'var(--blue-deep)', border: '1px solid var(--blue-soft)', borderRadius: '9999px', fontSize: '16px', fontWeight: 600, fontFamily: 'inherit', cursor: 'pointer', marginLeft: acceptedApp ? 0 : 'auto' }}>
                        {tr('Mark as Complete')}
                      </button>
                    </div>
                  )}
                  {/* Not fully trusted yet: no review, and say plainly why and what
                      unlocks it, rather than leaving a blank space where the
                      button would be. */}
                  {need.status === 'COMPLETED' && !reviewedNeeds.has(need.id) && acceptedApp
                    && !fullyTrustedHelperIds.has(acceptedApp.helperId) && (
                    <div style={{ borderTop: '1px solid var(--hairline)', marginTop: '14px', paddingTop: '14px', display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '12px', flexWrap: 'wrap' }}>
                      <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', margin: 0, maxWidth: '44ch' }}>
                        {tr('Helped by {name}. You can leave a review once you two are fully trusted friends.').split('{name}').map((part, i) => (i === 0 ? part : <span key={i}><strong style={{ color: 'var(--ink)' }}><PersonLink userId={acceptedApp.helperId}>{acceptedApp.helperName}</PersonLink></strong>{part}</span>))}
                      </p>
                      <button className="do" onClick={() => setTab('connections')}
                        style={{ height: '42px', padding: '0 20px', background: 'var(--canvas)', color: 'var(--ink-slate)', border: '1px solid var(--border)', borderRadius: '10px', fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: 'inherit', cursor: 'pointer' }}>
                        {tr('Build trust together')}
                      </button>
                    </div>
                  )}
                  {need.status === 'COMPLETED' && !reviewedNeeds.has(need.id) && acceptedApp
                    && fullyTrustedHelperIds.has(acceptedApp.helperId) && (
                    <div style={{ borderTop: '1px solid var(--hairline)', marginTop: '14px', paddingTop: '14px' }}>
                      {reviewingNeed === need.id ? (
                        <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
                          <p style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)' }}>{tr('Rate your helper')}</p>
                          <StarPicker value={reviewForm.rating} onChange={r => setReviewForm(f => ({...f, rating: r}))} />
                          <div style={{ display: 'flex', flexWrap: 'wrap', gap: '8px' }}>
                            {REVIEW_TAGS.map(tag => (
                              <button key={tag} type="button" aria-pressed={reviewForm.tags.includes(tag)} onClick={() => toggleTag(tag)} style={{
                                fontSize: 'var(--text-sm)', padding: '5px 14px', minHeight: '44px', borderRadius: '9999px',
                                border: '1px solid', transition: 'background-color 0.15s ease-out, color 0.15s ease-out, border-color 0.15s ease-out',
                                borderColor: reviewForm.tags.includes(tag) ? 'var(--action-fill)' : 'var(--border)',
                                background: reviewForm.tags.includes(tag) ? 'var(--action-fill)' : 'var(--canvas)',
                                color: reviewForm.tags.includes(tag) ? 'var(--action-ink)' : 'var(--ink-slate)', cursor: 'pointer',
                              }}>{tr(tag)}</button>
                            ))}
                          </div>
                          <textarea value={reviewForm.comment} onChange={e => setReviewForm(f => ({...f, comment: e.target.value}))}
                            aria-label={tr('Add a comment (optional)')} placeholder={tr('Add a comment (optional)')} rows={2}
                            style={{ width: '100%', border: '1px solid var(--border)', borderRadius: '12px', padding: '10px 14px', fontSize: 'var(--text-sm)', fontFamily: 'inherit', resize: 'vertical' }} />
                          <label style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', cursor: 'pointer' }}>
                            <input type="checkbox" checked={reviewForm.safetyConcern} onChange={e => setReviewForm(f => ({...f, safetyConcern: e.target.checked}))} />
                            {tr('Flag a safety concern')}
                          </label>
                          <div className="btn-row" style={{ display: 'flex', gap: '8px' }}>
                            <button onClick={() => submitReview(need)} disabled={submittingReview} className="btn-confirm" style={{ flex: 1, padding: '10px' }}>
                              {submittingReview ? tr('Submitting...') : tr('Submit Review')}
                            </button>
                            <button onClick={() => setReviewingNeed(null)} className="btn-ghost">{tr('Cancel')}</button>
                          </div>
                        </div>
                      ) : (
                        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '12px', flexWrap: 'wrap' }}>
                          {acceptedApp && <span style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)' }}>{tr('Helped by')}{' '}<strong style={{ color: 'var(--ink)' }}><PersonLink userId={acceptedApp.helperId}>{acceptedApp.helperName}</PersonLink></strong></span>}
                          <button onClick={() => { setReviewForm(EMPTY_REVIEW); setReviewingNeed(need.id); }} style={{ height: '42px', padding: '0 20px', background: 'var(--canvas)', color: 'var(--ink-slate)', border: '1px solid var(--border)', borderRadius: '10px', fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: 'inherit', cursor: 'pointer', marginLeft: acceptedApp ? 0 : 'auto' }}>
                            {tr('★ Leave a Review')}
                          </button>
                        </div>
                      )}
                    </div>
                  )}
                  {need.status === 'COMPLETED' && reviewedNeeds.has(need.id) && (
                    <p style={{ fontSize: 'var(--text-sm)', color: 'var(--green-deep)', fontWeight: 500, borderTop: '1px solid var(--hairline)', marginTop: '14px', paddingTop: '14px' }}>{tr('Review submitted')}</p>
                  )}
                </div>
                );
              })}
              </div>
            </div>
          )}

          <LeaveDialog keptHere isWriting={isAsking} />

          {/* Post Request form — lives inside My Requests */}
          {tab === 'post' && (
            <div role="region" aria-label={tr('Ask Help')}>
              <button type="button" className="page-back" onClick={() => setTab('needs')}>{tr('Back')}</button>
              <h1 className="page-title">{tr('Ask Help')}</h1>
              <p className="page-lead">
                {tr('Tell us what you need. Helpers near you will offer to assist. It only takes a minute.')}
              </p>
              {['primer', 'blocked', 'denied'].includes(locationStatus) && (
                <div style={{ marginBottom: '20px' }}>
                  {locationStatus === 'primer' && (
                    <LocationPrimer onEnable={requestLocation} onManual={() => { setLocationStatus('denied'); loadHelpers(); }} />
                  )}
                  {locationStatus === 'blocked' && (
                    <LocationBlocked onRetry={requestLocation} onManual={() => setLocationStatus('denied')} />
                  )}
                  {locationStatus === 'denied' && <LocationPrompt onResolved={takeTypedPlace} />}
                </div>
              )}
              <form onSubmit={postNeed} noValidate style={{ display: 'flex', flexDirection: 'column', gap: '20px', background: 'var(--canvas)', borderRadius: '18px', padding: '28px', border: '1px solid var(--border)' }}>
                <div className="cols">
                <div className="col">
                <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                  <label htmlFor="need-title" style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)' }}>{tr('What do you need help with?')}</label>
                  <SmoothInput id="need-title" value={needForm.title} onChange={e => setNeedForm(f => ({...f, title: e.target.value}))}
                    placeholder={tr('e.g. Help with grocery shopping')} required
                    style={{ width: '100%', boxSizing: 'border-box', height: '48px', border: '1.5px solid var(--border)', borderRadius: '12px', padding: '0 16px', fontSize: '16px', fontFamily: 'inherit', color: 'var(--ink)' }}
                    onFocus={focusIn} onBlur={focusOut} />
                </div>
                <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                  <label htmlFor="need-description" style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)' }}>{tr('Add a few details')}</label>
                  <textarea id="need-description" value={needForm.description} onChange={e => setNeedForm(f => ({...f, description: e.target.value}))}
                    placeholder={tr('When do you need it, and anything that would help the helper...')} rows={4}
                    style={{ width: '100%', boxSizing: 'border-box', border: '1.5px solid var(--border)', borderRadius: '12px', padding: '12px 16px', fontSize: '16px', fontFamily: 'inherit', color: 'var(--ink)', resize: 'vertical', lineHeight: 1.5 }}
                    onFocus={focusIn} onBlur={focusOut} />
                </div>
                </div>

                <div className="col">
                <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                  <span id="need-category-label" style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)' }}>{tr('What kind of help?')}</span>
                  {/* Real buttons with radio semantics — plain divs are invisible
                      to keyboards and screen readers. */}
                  <div role="radiogroup" aria-labelledby="need-category-label" style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(140px, 1fr))', gap: '10px' }}>
                    {['COMPANIONSHIP', 'TRANSPORTATION', 'ERRANDS', 'CLEANING', 'OTHER'].map(key => {
                      const selected = needForm.category === key;
                      return (
                        <button type="button" key={key} role="radio" aria-checked={selected}
                          onClick={() => setNeedForm(f => ({ ...f, category: key }))}
                          style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', border: `2px solid ${selected ? 'var(--blue-deep)' : 'var(--border)'}`, background: selected ? 'var(--blue-wash)' : 'var(--canvas)', borderRadius: '12px', padding: '14px', cursor: 'pointer', fontFamily: 'inherit' }}>
                          <span style={{ fontSize: 'var(--text-sm)', fontWeight: 600, color: selected ? 'var(--ink)' : 'var(--ink-slate-dark)' }}>{catLabel(key)}</span>
                        </button>
                      );
                    })}
                  </div>
                  {needForm.category === 'OTHER' && (
                    <SmoothInput id="need-category-other" value={needForm.categoryOther} onChange={e => setNeedForm(f => ({ ...f, categoryOther: e.target.value }))}
                      placeholder={tr('Please tell us what kind of help')} required autoFocus
                      style={{ width: '100%', boxSizing: 'border-box', height: '48px', border: '1.5px solid var(--border)', borderRadius: '12px', padding: '0 16px', fontSize: '16px', fontFamily: 'inherit', color: 'var(--ink)', marginTop: '4px' }}
                      onFocus={focusIn} onBlur={focusOut} />
                  )}
                </div>

                <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
                  <span id="need-urgency-label" style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)' }}>{tr('How urgent is it?')}</span>
                  <div role="radiogroup" aria-labelledby="need-urgency-label" style={{ display: 'flex', gap: '10px' }}>
                    {[['NORMAL', tr('Normal')], ['URGENT', tr('Urgent')]].map(([key, label]) => {
                      const selected = needForm.urgency === key;
                      return (
                        <button type="button" key={key} role="radio" aria-checked={selected}
                          onClick={() => setNeedForm(f => ({ ...f, urgency: key }))}
                          style={{ flex: 1, display: 'flex', alignItems: 'center', gap: '8px', border: `2px solid ${selected ? 'var(--blue-deep)' : 'var(--border)'}`, background: selected ? 'var(--blue-wash)' : 'var(--canvas)', borderRadius: '12px', padding: '13px 16px', cursor: 'pointer', fontFamily: 'inherit' }}>
                          <span aria-hidden style={{ width: '20px', height: '20px', borderRadius: '50%', border: selected ? '6px solid var(--blue-deep)' : '2px solid var(--ring-idle)', background: 'var(--canvas)', boxSizing: 'border-box', flexShrink: 0 }} />
                          <span style={{ fontSize: 'var(--text-sm)', fontWeight: selected ? 700 : 600, color: selected ? 'var(--ink)' : 'var(--ink-slate-dark)' }}>{label}</span>
                        </button>
                      );
                    })}
                  </div>
                </div>

                {!['primer', 'blocked'].includes(locationStatus) && <div style={{ display: 'flex', alignItems: 'center', gap: '8px', fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', padding: '2px 0' }}>
                  <span style={{ width: '8px', height: '8px', borderRadius: '50%', flexShrink: 0, background: locationStatus === 'granted' ? 'var(--blue-deep)' : locationStatus === 'denied' ? 'var(--idle-grey)' : 'var(--border)' }} />
                  {locationStatus === 'asking' && tr('Getting your location…')}
                  {locationStatus === 'granted' && tr('Location on. Nearby helpers will be matched first.')}
                  {['primer', 'blocked', 'denied'].includes(locationStatus) && tr('You can post without a location. Helpers will see it lower in their list.')}
                  {locationStatus === 'idle' && (
                    <button type="button" onClick={requestLocation} style={{ background: 'none', border: 'none', cursor: 'pointer', fontSize: 'var(--text-sm)', color: 'var(--blue-deep)', padding: 0, fontWeight: 600 }}>
                      {tr('Share location to reach nearby helpers first')}
                    </button>
                  )}
                </div>}
                </div>
                </div>
                {postMsg && <p role="alert" style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', fontWeight: 500 }}>{postMsg}</p>}
                <button type="submit" disabled={posting} className="btn-cap" style={{ height: '50px', background: 'var(--action-fill)', color: 'var(--action-ink)', border: 'none', borderRadius: '12px', fontSize: '16px', fontWeight: 600, fontFamily: 'inherit', cursor: 'pointer' }}>
                  {posting ? tr('Posting...') : tr('Post Help')}
                </button>
              </form>
            </div>
          )}

        </div>
      </main>
    </div>
  );
}
