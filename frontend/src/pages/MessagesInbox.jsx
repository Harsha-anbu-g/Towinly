import { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import NavBar from '../components/NavBar';
import PersonLink from '../components/PersonLink';
import BlurFade from '../components/magic/BlurFade';
import { listMyConnections } from '../api/connections';
import { getFamilyJourney } from '../api/family';
import LoadFailed from '../components/LoadFailed';
import SmoothInput from '../components/SmoothInput';
import SegmentedTabs, { SegmentEmpty } from '../components/SegmentedTabs';
import { useAuth } from '../context/useAuth';
import { pollVisible } from '../lib/pollVisible';
import { useWide } from '../lib/useWide';
import { parseServerDate } from '../lib/utils';
import { toInitials } from '../lib/initials';
import { tr } from '../i18n';

const SF = `-apple-system, 'SF Pro Display', system-ui, sans-serif`;
const SFText = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;

const TRUST_LABELS = {
  get DISCOVERED() { return tr('Just Connected'); },
  get MESSAGING() { return tr('Messaging'); },
  get PHONE_CALL() { return tr('Phone Ready'); },
  get VIDEO_CALL() { return tr('Video Ready'); },
  get VERIFIED() { return tr('Social Media'); },
  get FIRST_MEET() { return tr('Ready to Meet'); },
  get TRUSTED() { return tr('Fully Trusted'); },
};

function timeAgo(iso) {
  const date = parseServerDate(iso);
  if (!date) return '';
  const secs = Math.floor((Date.now() - date.getTime()) / 1000);
  if (secs < 60)   return tr('now');
  if (secs < 3600) return tr('{mins}m', { mins: Math.floor(secs / 60) });
  if (secs < 86400) return tr('{hours}h', { hours: Math.floor(secs / 3600) });
  const d = Math.floor(secs / 86400);
  if (d < 7)  return tr('{days}d', { days: d });
  if (d < 30) return tr('{weeks}w', { weeks: Math.floor(d / 7) });
  return tr('{months}mo', { months: Math.floor(d / 30) });
}


const Avatar = ({ name, size = 52 }) => (
  <div style={{
    width: `${size}px`,
    height: `${size}px`,
    borderRadius: '50%',
    background: 'var(--slate-tint)',
    border: '1px solid var(--slate-soft)',
    color: 'var(--ink-slate)',
    flexShrink: 0,
    display: 'flex',
    alignItems: 'center',
    justifyContent: 'center',
    fontSize: `${Math.round(size * 0.36)}px`,
    fontWeight: 600,
    fontFamily: SF,
  }}>
    {toInitials(name)}
  </div>
);

const listStyle = { display: 'flex', flexDirection: 'column', gap: '14px', marginBottom: '16px' };
const rowStyle = {
  width: '100%', border: '1px solid var(--border)', borderRadius: '18px',
  padding: '14px 18px', display: 'flex', alignItems: 'center', gap: '14px',
  cursor: 'pointer', textAlign: 'left', fontFamily: SFText, minHeight: '44px',
};

// The inbox is grouped by who each chat is with. A helper's chat with a family
// member, and a family member's chat with their parent, both belong under
// "Family". Every heading this account can ever fill stays on screen even
// while empty, in a fixed order — one-to-one chats first, then Groups, then
// Family (user calls 2026-08-02). Only a bucket the role can never fill
// (e.g. a helper chatting with another helper) is left out.
const ROLE_TAB_ORDER = {
  // Friends: elder ↔ elder or helper ↔ helper, friends who just chat (PEER).
  ELDER: ['Helpers', 'Friends', 'Groups', 'Family'],
  HELPER: ['Elders', 'Friends', 'Groups', 'Family'],
  FAMILY: ['Helpers', 'Groups', 'Family'],
};
const DEFAULT_TAB_ORDER = ['Elders', 'Helpers', 'Friends', 'Groups', 'Family'];
const EMPTY_TAB_COPY = {
  get groups() { return tr('No group chats yet. When a friendship is shared with family, its updates will show here.'); },
  get elders() { return tr('No chats with elders yet. Offer to help on your dashboard to start one.'); },
  get helpers() { return tr('No chats with helpers yet. Connect with someone on your dashboard to start one.'); },
  get family() { return tr('No family chats yet. When a family member joins you here, your chat with them will show up.'); },
  get friends() { return tr('No friends to chat with yet. Find people like you under Add Friends on your dashboard.'); },
};
function sectionOf(c) {
  if (c.type === 'PEER') return 'Friends';
  if (c.otherUserRole === 'HELPER') return 'Helpers';
  if (c.otherUserRole === 'FAMILY') return 'Family';
  if (c.type === 'FAMILY') return 'Family';   // a parent↔family chat, the family member's side
  return 'Elders';
}

const REFRESH_MS = 30000;
const PANE_REFRESH_MS = 15000;

export default function MessagesInbox({ pane = false, openId = null, openFamily = false, refreshKey = 0 }) {
  const navigate = useNavigate();
  const { user } = useAuth();
  const wide = useWide();
  const [connections, setConnections] = useState([]);
  const [loading, setLoading] = useState(true);
  const [failed, setFailed] = useState(false);
  const [query, setQuery] = useState('');
  const [journeyThreads, setJourneyThreads] = useState([]);
  const [tab, setTab] = useState(null);

  const loaded = useRef(false);

  const loadChats = useCallback(() => listMyConnections()
    .then(r => { loaded.current = true; setConnections(r); setFailed(false); })
    .catch(() => { if (!loaded.current) setFailed(true); })
    .finally(() => setLoading(false)), []);

  const loadThreads = useCallback(() => {
    // Family updates threads a linked family member can read (their parents'
    // shared friendships at Ready to Meet or beyond).
    return getFamilyJourney().then(r => {
      const rows = [];
      for (const e of (r?.elders || [])) {
        for (const h of (e.sharedHelpers || [])) {
          if (h.stageIndex >= 5) {
            rows.push({ id: h.connectionId, title: `${e.elderName} & ${h.helperName}`, photo: h.helperPhotoUrl || null });
          }
        }
      }
      setJourneyThreads(rows);
    }).catch(() => {});
  }, []);

  useEffect(() => pollVisible(loadThreads, REFRESH_MS), [loadThreads]);

  useEffect(() => pollVisible(loadChats, pane ? PANE_REFRESH_MS : REFRESH_MS), [pane, loadChats, refreshKey]);

  const retry = () => { loadChats(); loadThreads(); };
  const openChat = (path) => navigate(path, { replace: pane });


  // As a participant, my own shared friendships carry the same group thread.
  const participantThreads = connections
    .filter(c => c.status === 'ACTIVE' && c.sharedWithFamily
      && (c.currentTrustLevel === 'FIRST_MEET' || c.currentTrustLevel === 'TRUSTED'))
    .map(c => ({ id: c.id, title: tr('You & {otherUserName}', { otherUserName: c.otherUserName }), photo: null }));
  const groupThreads = [
    ...participantThreads,
    ...journeyThreads.filter(t => !participantThreads.some(p => p.id === t.id)),
  ];

  const active = connections
    .filter(c => c.status === 'ACTIVE' || c.status === 'PAUSED')
    .sort((a, b) => {
      const ta = a.lastMessageAt ? new Date(a.lastMessageAt) : new Date(a.createdAt);
      const tb = b.lastMessageAt ? new Date(b.lastMessageAt) : new Date(b.createdAt);
      return tb - ta;
    });

  const q = query.trim().toLowerCase();
  const filtered = q
    ? active.filter(c =>
        (c.otherUserName || '').toLowerCase().includes(q) ||
        (c.otherUserContext || '').toLowerCase().includes(q) ||
        (c.lastMessagePreview || '').toLowerCase().includes(q))
    : active;

  const buckets = { Elders: [], Helpers: [], Friends: [], Family: [] };
  for (const c of filtered) buckets[sectionOf(c)].push(c);
  const hasAnyConversation = active.length > 0 || groupThreads.length > 0;

  const groupRow = (t) => (
    <button
      key={t.id}
      onClick={() => openChat(`/messages/${t.id}?channel=family`)}
      className="inbox-row"
      aria-current={openFamily && t.id === openId ? 'true' : undefined}
      style={rowStyle}
    >
      <span style={{
        width: '46px', height: '46px', borderRadius: '50%', flexShrink: 0,
        background: 'var(--blue-wash)', display: 'flex', alignItems: 'center', justifyContent: 'center',
      }}>
        <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="var(--blue-deep)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
          <path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/>
          <path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/>
        </svg>
      </span>
      <span style={{ minWidth: 0 }}>
        <span style={{ display: 'block', fontSize: '16px', fontWeight: 600, color: 'var(--ink)' }}>
          {tr('Family updates')}
        </span>
        <span style={{ display: 'block', fontSize: 'var(--text-sm)', color: 'var(--ink-3)', marginTop: '2px' }}>
          {tr('{title}: everyone reads the same notes', { title: t.title })}
        </span>
      </span>
    </button>
  );

  const convRow = (c) => {
    // Family chats have no trust ladder — a parent↔child link never shows a
    // trust stage like "Just Connected" (user call 2026-07-26).
    // Friends who just chat (PEER) have no ladder either.
    const trustLabel = ['Family', 'Friends'].includes(sectionOf(c)) ? null : TRUST_LABELS[c.currentTrustLevel];
    const isOpen = !openFamily && c.id === openId;
    const unread = isOpen ? 0 : c.unreadCount;
    return (
      <div key={c.id} className="inbox-row" data-open={isOpen || undefined} style={{ ...rowStyle, position: 'relative' }}>
        <button
          type="button"
          onClick={() => openChat(`/messages/${c.id}`)}
          className="inbox-open"
          aria-current={isOpen ? 'true' : undefined}
          aria-describedby={[trustLabel && `stage-${c.id}`, `when-${c.id}`, `last-${c.id}`].filter(Boolean).join(' ')}
        >
          <span className="sr-only">
            {tr('Chat with {name}', { name: [c.otherUserName || tr('User'), c.otherUserContext && `(${c.otherUserContext})`].filter(Boolean).join(' ') })}
            {unread > 0 && `. ${tr('{count} unread', { count: unread })}`}
          </span>
        </button>
        <PersonLink userId={c.otherUserId} photo>
          <Avatar name={c.otherUserName} />
        </PersonLink>
        <div style={{ flex: 1, minWidth: 0 }}>
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '8px', marginBottom: '3px' }}>
            {/* flexWrap: on narrow screens the trust pill drops under the name
                instead of squeezing it. */}
            <span style={{ display: 'flex', alignItems: 'center', gap: '4px 8px', minWidth: 0, flexWrap: 'wrap' }}>
              <span style={{
                fontSize: '16px', fontWeight: unread > 0 ? 700 : 600,
                color: 'var(--ink)', fontFamily: SF,
                whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis',
              }}>
                <PersonLink userId={c.otherUserId}>{c.otherUserName || tr('User')}</PersonLink>
                {/* A helper sees whose family this person is: "Sarah (Margaret's family)". */}
                {c.otherUserContext && (
                  <span style={{ fontWeight: 400, color: 'var(--ink-3)' }}> ({c.otherUserContext})</span>
                )}
              </span>
              {trustLabel && (
                <span id={`stage-${c.id}`} className="inbox-trust-pill" style={{
                  fontSize: '13px', fontWeight: 600, fontFamily: SFText,
                  color: 'var(--trust-gold)', background: 'var(--surface)',
                  border: '1px solid var(--border)', borderRadius: '9999px',
                  padding: '1px 8px', whiteSpace: 'nowrap', flexShrink: 0,
                  letterSpacing: '0.1px',
                }}>
                  {trustLabel}
                </span>
              )}
            </span>
            <span style={{ fontSize: 'var(--text-xs)', color: 'var(--ink-4)', flexShrink: 0, fontFamily: SFText }}>
              <span id={`when-${c.id}`}>{timeAgo(c.lastMessageAt)}</span>
            </span>
          </div>
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '8px' }}>
            <p id={`last-${c.id}`} className="full" style={{
              fontSize: 'var(--text-sm)', margin: 0,
              color: unread > 0 ? 'var(--ink)' : 'var(--ink-3)',
              fontWeight: unread > 0 ? 500 : 400,
              whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis',
            }}>
              {c.lastMessagePreview || tr('No messages yet')}
            </p>
            {unread > 0 && (
              <span style={{
                background: 'var(--badge-red)', color: 'var(--canvas)',
                fontSize: '13px', fontWeight: 600, fontFamily: SFText,
                borderRadius: '9999px', padding: '2px 7px',
                flexShrink: 0, minWidth: '20px', textAlign: 'center',
              }}>
                {unread}
              </span>
            )}
          </div>
        </div>
        <svg className="inbox-chevron" width="10" height="16" viewBox="0 0 10 16" fill="none" style={{ flexShrink: 0, marginLeft: '4px' }}>
          <path d="M1.5 1L8.5 8L1.5 15" stroke="#c0c0c5" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"/>
        </svg>
      </div>
    );
  };

  // One group of chats on screen at a time, switched with tabs at the top —
  // same segmented-tab pattern as the Family page's Controls / My family tabs
  // (user call 2026-07-26). Tabs stay fixed per role; a tab with no chats
  // shows a friendly empty note instead of disappearing.
  const tabNames = ROLE_TAB_ORDER[user?.role] || DEFAULT_TAB_ORDER;
  const sections = tabNames.map(name => name === 'Groups'
    ? { id: 'groups', label: tr('Groups'), rows: q ? [] : groupThreads, renderRow: groupRow }
    : { id: name.toLowerCase(), label: tr(name), rows: buckets[name], renderRow: convRow });
  const openChatRow = active.find(c => c.id === openId);
  const openTab = openFamily ? 'groups' : openChatRow && sectionOf(openChatRow).toLowerCase();
  // Land on the open chat's tab, or on the first one that has a conversation.
  const activeTab = [tab, !q && openTab].find(id => sections.some(s => s.id === id))
    || sections.find(s => s.id === openTab && s.rows.length > 0)?.id
    || (sections.find(s => s.rows.length > 0) || sections[0]).id;
  const unreadIn = (id) => active.filter(c => sectionOf(c).toLowerCase() === id && c.unreadCount > 0
    && (openFamily || c.id !== openId)).length;
  const currentSection = sections.find(s => s.id === activeTab);

  const skeletons = [0, 1, 2].map(i => (
    <div key={i} style={{
      background: 'var(--canvas)', borderRadius: '14px', height: '76px',
      animation: 'skeleton-pulse 1.5s ease-in-out infinite',
      border: '1px solid var(--border)',
    }} />
  ));

  const noConversations = (
    <div className="empty" style={{
      background: 'var(--canvas)',
      border: '1px solid var(--border)',
      borderRadius: '18px',
      padding: '56px 24px',
      textAlign: 'center',
    }}>
      <div style={{
        width: '64px', height: '64px', borderRadius: '50%',
        background: 'var(--blue-wash)', margin: '0 auto 16px',
        display: 'flex', alignItems: 'center', justifyContent: 'center',
      }}>
        <svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
          <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/>
        </svg>
      </div>
      <p style={{ fontSize: 'var(--text-base)', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px', fontFamily: SF }}>
        {tr('No conversations yet')}
      </p>
      <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', marginBottom: '20px' }}>
        {tr('Connect with someone on your dashboard to start chatting.')}
      </p>
      <button
        onClick={() => navigate('/dashboard')}
        style={{
          background: 'var(--action-fill)', color: 'var(--action-ink)', border: 'none',
          borderRadius: '9999px', padding: '10px 22px',
          fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: SFText, cursor: 'pointer',
        }}
      >
        {tr('Go to Dashboard')}
      </button>
    </div>
  );

  const searchBox = (
    <BlurFade delay={1} className="list-search">
      <div style={{ position: 'relative', marginBottom: '18px' }}>
        <span style={{ position: 'absolute', left: '16px', top: '50%', transform: 'translateY(-50%)', display: 'flex' }}>
          <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="var(--ink-4)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
            <circle cx="11" cy="11" r="8"/><line x1="21" y1="21" x2="16.65" y2="16.65"/>
          </svg>
        </span>
        <SmoothInput
          value={query}
          onChange={e => setQuery(e.target.value)}
          placeholder={tr('Search conversations')}
          aria-label={tr('Search conversations')}
          style={{
            width: '100%', boxSizing: 'border-box', height: '48px',
            border: '1.5px solid var(--border)', borderRadius: '9999px',
            padding: '0 18px 0 44px', fontSize: '16px', fontFamily: SFText,
            color: 'var(--ink)', background: 'var(--canvas)',
            transition: 'border-color 0.15s',
          }}
          onFocus={e => e.currentTarget.style.borderColor = 'var(--blue)'}
          onBlur={e => e.currentTarget.style.borderColor = 'var(--border)'}
        />
      </div>
    </BlurFade>
  );

  const tabStrip = (
    <div className="inbox-tabs" style={{ marginBottom: '18px' }}>
      <SegmentedTabs
        segments={sections.map(s => ({ id: s.id, label: s.label, count: unreadIn(s.id), notify: true }))}
        value={activeTab}
        onChange={setTab}
        label={tr("Filter conversations by who they're with")}
      />
    </div>
  );

  const rows = currentSection.rows.map((r, i) => currentSection.renderRow(r, i, currentSection.rows));
  const noRows = (
    <SegmentEmpty icon={
      <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
        <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/>
      </svg>
    }>
      {q ? tr('No conversations here match “{trim}”.', { trim: query.trim() }) : EMPTY_TAB_COPY[currentSection.id]}
    </SegmentEmpty>
  );

  if (pane) {
    return (
      <aside className="chat-list" aria-label={tr('Messages')}>
        <div className="chat-list-top">
          <h1 className="page-title">{tr('Messages')}</h1>
          {hasAnyConversation && searchBox}
          {hasAnyConversation && tabStrip}
        </div>
        <div className="chat-list-rows">
          {loading && skeletons}
          {!loading && hasAnyConversation && (rows.length > 0 ? rows : noRows)}
          {!loading && !hasAnyConversation && (failed ? <LoadFailed onRetry={retry} /> : noConversations)}
        </div>
      </aside>
    );
  }

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)', fontFamily: SFText }}>
      <NavBar />

      <BlurFade delay={1}>
        <div className="page" style={{ paddingBottom: 0 }}>
          <h1 className="page-title">{tr('Messages')}</h1>
          <p className="page-lead">{tr('Your conversations with trusted connections.')}</p>
        </div>
      </BlurFade>

      <div className="page" style={{ paddingTop: 0 }}>
        {loading && <div style={{ display: 'flex', flexDirection: 'column', gap: '10px' }}>{skeletons}</div>}

        {!loading && failed && <LoadFailed onRetry={retry} />}

        {!loading && !failed && !hasAnyConversation && <BlurFade delay={2}>{noConversations}</BlurFade>}

        {!loading && hasAnyConversation && (
          <>
            {wide
              ? <div className="list-bar">{tabStrip}{searchBox}</div>
              : <>{searchBox}{tabStrip}</>}
            {rows.length > 0 ? <div style={listStyle}>{rows}</div> : noRows}
          </>
        )}
      </div>
    </div>
  );
}
