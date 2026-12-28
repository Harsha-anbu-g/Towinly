import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { listMyConnections } from '../api/connections';
import { getFamilyJourney } from '../api/family';
import { getUserProfile, listEarlierMessages, listMessages, markMessagesSeen, reportUser, sendMessage } from '../api/messages';
import { useGoBack } from '../lib/useGoBack';
import { pollVisible } from '../lib/pollVisible';
import { parseServerDate } from '../lib/utils';
import PersonLink from '../components/PersonLink';
import LeaveDialog from '../components/LeaveDialog';
import BlockButton from '../components/BlockButton';
import LoadFailed from '../components/LoadFailed';
import NavBar from '../components/NavBar';
import { ResumeButton } from '../components/PausedCard';
import Avatar from '../components/ui/Avatar';
import TrustShell from '../components/TrustShell';
import { useToast } from '../context/useToast';
import { useAuth } from '../context/useAuth';
import { useWide } from '../lib/useWide';
import { dateLocale, tr } from '../i18n';
import MessagesInbox from './MessagesInbox';

const TRUST_LABELS = {
  get DISCOVERED() { return tr('Just Connected'); },
  get MESSAGING() { return tr('Messaging'); },
  get PHONE_CALL() { return tr('Phone Ready'); },
  get VIDEO_CALL() { return tr('Video Ready'); },
  get VERIFIED() { return tr('Social Media'); },
  get FIRST_MEET() { return tr('Ready to Meet'); },
  get TRUSTED() { return tr('Fully Trusted'); },
};

const TRUST_BANNERS = {
  PHONE_CALL: { get text() { return tr('Ready for a phone call? Share your number when comfortable.'); } },
  VIDEO_CALL:  { get text() { return tr('Time for a video call? Exchange details when ready.'); } },
  VERIFIED:    { get text() { return tr('Ready to share social media? Exchange your pages when comfortable.'); } },
  FIRST_MEET:  { get text() { return tr('Planning your first meet? Choose a public place.'); } },
  TRUSTED:     { get text() { return tr('Fully trusted connection. Enjoy your friendship.'); } },
};


const PAGE_SIZE = 50;
const MESSAGE_LIMIT = 2000;
const NEAR_END_PX = 120;

const SF = `-apple-system, 'SF Pro Display', system-ui, sans-serif`;
const SFText = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;

export default function Messages() {
  const { connectionId } = useParams();
  const [searchParams] = useSearchParams();
  // The family updates thread rides this same page as a small group chat
  // (user call 2026-07-19): elder, helper and family all read the same notes.
  const isFamilyThread = searchParams.get('channel') === 'family';
  const { user } = useAuth();
  const myUserId = user?.userId;
  const wide = useWide();
  const [changes, setChanges] = useState(0);
  const onChange = useCallback(() => setChanges(n => n + 1), []);
  return (
    <div className="chat-page">
      {wide && <NavBar refreshKey={changes} />}
      <div className="chat-panes">
        {wide && <MessagesInbox pane openId={connectionId} openFamily={isFamilyThread} refreshKey={changes} />}
        <OpenChat connectionId={connectionId} isFamilyThread={isFamilyThread} myUserId={myUserId} onChange={onChange} />
      </div>
    </div>
  );
}

function OpenChat(props) {
  const chatKey = `${props.myUserId}/${props.connectionId}/${props.isFamilyThread}`;
  const [texts, setTexts] = useState({});
  const [sendingIn, setSendingIn] = useState({});
  const setText = useCallback((change) => setTexts(all => ({ ...all, [chatKey]: change(all[chatKey] ?? '') })), [chatKey]);
  const setSending = useCallback((on) => setSendingIn(all => ({ ...all, [chatKey]: on })), [chatKey]);
  return (
    <Thread key={chatKey} {...props} text={texts[chatKey] ?? ''} setText={setText}
      sending={Boolean(sendingIn[chatKey])} setSending={setSending} />
  );
}

function Thread({ connectionId, isFamilyThread, myUserId, onChange, text, setText, sending, setSending }) {
  const goBack = useGoBack('/messages');
  const navigate = useNavigate();
  const { toast } = useToast();
  const sendVersion = useRef(0);

  const [newestPage, setNewestPage] = useState([]);
  const [kept, setKept] = useState([]);
  const [total, setTotal] = useState(0);
  const [loadingEarlier, setLoadingEarlier] = useState(false);
  const messages = useMemo(() => {
    const shown = new Set(newestPage.map(m => m.id));
    return [...kept.filter(m => !shown.has(m.id)), ...newestPage];
  }, [kept, newestPage]);
  const [sent, setSent] = useState(false);
  const [loadState, setLoadState] = useState('loading');
  const [friendship, setFriendship] = useState(undefined);
  const [friendsFailed, setFriendsFailed] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const [otherName, setOtherName] = useState('');
  // Guardian mode: set only when this chat belongs to a parent I write for.
  const [otherContext, setOtherContext] = useState('');
  const [otherUserId, setOtherUserId] = useState(null);
  const [otherPhotoUrl, setOtherPhotoUrl] = useState(null);
  const [otherTrustScore, setOtherTrustScore] = useState(null);
  const [trustLevel, setTrustLevel] = useState(null);
  const [showReport, setShowReport] = useState(false);
  const [reportForm, setReportForm] = useState({ reason: 'Inappropriate Behavior', description: '' });
  const [reporting, setReporting] = useState(false);
  const [reportMsg, setReportMsg] = useState('');
  const bottomRef = useRef(null);
  const lastMsgIdRef = useRef(null);
  const listRef = useRef(null);
  const nearEnd = useRef(true);
  const heightBefore = useRef(null);

  const loadFriendship = useCallback(() => {
    return listMyConnections().then(rows => {
      const conn = rows.find(c => c.id === connectionId);
      setFriendship(conn ?? null);
      setFriendsFailed(false);
      if (conn) {
        setOtherName(conn.otherUserName || tr('User'));
        // A helper sees whose family this person is: "Sarah (Margaret's family)".
        setOtherContext(conn.otherUserContext || '');
        setOtherUserId(conn.otherUserId);
        // Family links have no trust ladder — a chat with your parent or child
        // never shows a trust stage like "Just Connected" (user call 2026-07-26).
        const isFamilyLink = conn.type === 'FAMILY' || conn.otherUserRole === 'FAMILY';
        // Friends who just chat (an elder with an elder, a helper with a helper)
        // have no trust ladder at all, so no stage pill or banner either.
        if (!isFamilyLink && conn.type !== 'PEER') setTrustLevel(conn.currentTrustLevel);
        if (conn.otherUserId) {
          getUserProfile(conn.otherUserId).then(p => {
            setOtherPhotoUrl(p.photoUrl || null);
            setOtherTrustScore(p.trustScore ?? null);
          }).catch(() => {});
        }
      } else {
        // Family viewers aren't participants of the underlying connection — resolve
        // the family updates thread's names through the journey instead.
        getFamilyJourney().then(j => {
          for (const e of (j?.elders || [])) {
            const h = (e.sharedHelpers || []).find(s => s.connectionId === connectionId);
            if (!h) continue;
            setOtherPhotoUrl(h.helperPhotoUrl || null);
            if (isFamilyThread) {
              setOtherName(`${e.elderName} & ${h.helperName}`);
            }
            break;
          }
        }).catch(() => {});
      }
    }).catch(() => setFriendsFailed(true));
  }, [connectionId, isFamilyThread]);

  useEffect(() => { loadFriendship(); }, [loadFriendship, attempt]);

  useEffect(() => {
    const onVisible = () => { if (!document.hidden) loadFriendship(); };
    document.addEventListener('visibilitychange', onVisible);
    return () => document.removeEventListener('visibilitychange', onVisible);
  }, [loadFriendship]);

  useEffect(() => {
    let previous;
    let acknowledged;
    const stop = pollVisible(async signal => {
      const version = sendVersion.current;
      try {
        const page = await listMessages(connectionId, isFamilyThread, previous, signal);
        if (signal.aborted || document.hidden || sendVersion.current !== version) return;
        if (previous !== page) { setNewestPage(page.rows); setTotal(page.total); }
        previous = page;
        setLoadState('ready');
        if (isFamilyThread || !myUserId) return;
        const incoming = page.rows.findLast(m => m.senderId !== myUserId && !m.seenAt);
        if (!incoming || incoming.id === acknowledged) return;
        await markMessagesSeen(connectionId);
        acknowledged = incoming.id;
        onChange();
      } catch (err) {
        if (signal.aborted) return;
        const status = err?.response?.status;
        if (status === 404) { setLoadState('gone'); stop(); return; }
        setLoadState(prev => (status === 409 ? 'closed' : prev === 'ready' ? prev : 'failed'));
        // A failed receipt stays unacknowledged and retries on the next visible read.
      }
    }, 5000);
    return stop;
  }, [connectionId, isFamilyThread, myUserId, attempt, onChange]);

  useEffect(() => {
    // Scroll to a new message on the first load, when it is the person's own, or
    // when they are already near the end. Never while they read older ones.
    const newest = messages.at(-1);
    if (!newest || newest.id === lastMsgIdRef.current) return;
    const first = !lastMsgIdRef.current;
    lastMsgIdRef.current = newest.id;
    const mine = newest.senderId === myUserId || newest.actedByUserId === myUserId;
    if (first || mine || nearEnd.current) bottomRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages, myUserId]);

  // Older messages are added above, so the ones being read stay where they are.
  useLayoutEffect(() => {
    if (heightBefore.current == null || !listRef.current) return;
    listRef.current.scrollTop += listRef.current.scrollHeight - heightBefore.current;
    heightBefore.current = null;
  }, [kept]);

  async function showEarlier() {
    setLoadingEarlier(true);
    try {
      const older = await listEarlierMessages(connectionId, isFamilyThread, Math.floor(messages.length / PAGE_SIZE));
      const onScreen = new Set(messages.map(m => m.id));
      heightBefore.current = listRef.current?.scrollHeight ?? null;
      setKept([...older.filter(m => !onScreen.has(m.id)), ...messages]);
    } catch {
      toast.error(tr('Could not load earlier messages. Please try again.'));
    } finally { setLoadingEarlier(false); }
  }

  async function send(e) {
    e.preventDefault();
    const words = text;
    if (!words.trim()) return;
    setSending(true);
    try {
      const saved = await sendMessage(connectionId, isFamilyThread, words.trim());
      sendVersion.current += 1;
      setNewestPage(prev => prev.some(m => m.id === saved.id) ? prev : [...prev, saved]);
      setText(now => (now === words ? '' : now));
      onChange();
      setSent(true);
      setTimeout(() => setSent(false), 1200);
    } catch (err) {
      const status = err?.response?.status;
      if ([403, 404, 409].includes(status)) loadFriendship();
      toast.error(status === 409
        ? tr('This chat is closed right now.')
        : err?.response?.data?.message || tr('Message not sent. Press Send to try again.'));
    } finally { setSending(false); }
  }

  async function submitReport(e) {
    e.preventDefault();
    if (!otherUserId) return;
    setReporting(true);
    setReportMsg('');
    try {
      await reportUser(otherUserId, reportForm);
      setReportMsg(tr('Report submitted. Thank you.'));
      setReportForm({ reason: 'Inappropriate Behavior', description: '' });
    } catch (err) {
      setReportMsg(err?.response?.data?.message || tr('Could not submit report.'));
    } finally { setReporting(false); }
  }

  const fmtTime = (iso) => parseServerDate(iso)?.toLocaleTimeString(dateLocale(), { hour: 'numeric', minute: '2-digit' });
  const earnsTrust = friendship && !['FAMILY', 'PEER'].includes(friendship.type) && friendship.otherUserRole !== 'FAMILY';
  const lock = loadState === 'gone' || (friendship === null && !isFamilyThread) ? 'gone'
    : loadState === 'closed' ? 'closed'
      : friendship?.status === 'PAUSED' ? 'paused'
        : friendship && friendship.status !== 'ACTIVE' ? 'closed'
        : earnsTrust && !isFamilyThread && !friendship.openToFamily && friendship.currentTrustLevel === 'DISCOVERED' ? 'trust'
          : null;
  const mayOpen = lock !== null && lock !== 'gone';
  useEffect(() => (mayOpen ? pollVisible(loadFriendship, 5000) : undefined), [mayOpen, loadFriendship]);
  const isWriting = () => !lock && text.trim() !== '';
  const failed = loadState === 'failed' || (friendsFailed && !friendship && !isFamilyThread);
  const banner = trustLevel ? TRUST_BANNERS[trustLevel] : null;

  return (
    <div className="chat-thread" style={{
      background: 'var(--surface-pearl)',
      display: 'flex',
      justifyContent: 'center',
      fontFamily: SFText,
    }}>
     <div style={{
      width: '100%',
      maxWidth: 'calc(var(--page) + 2 * var(--gutter))',
      height: '100%',
      background: 'var(--canvas)',
      display: 'flex',
      flexDirection: 'column',
      borderLeft: '1px solid var(--border)',
      borderRight: '1px solid var(--border)',
     }}>
      {/* Chat header — iMessage style */}
      <header className="chat-header chat-row" style={{
        background: 'var(--canvas)',
        borderBottom: '1px solid var(--border)',
        padding: '12px 20px',
        display: 'flex',
        alignItems: 'center',
        gap: '14px',
        position: 'sticky',
        top: 0,
        zIndex: 10,
      }}>
        <button onClick={goBack} aria-label={tr('Back')} className="chat-back" style={{
          background: 'none',
          border: 'none',
          cursor: 'pointer',
          color: 'var(--blue-deep)',
          fontSize: '16px',
          fontFamily: SFText,
          fontWeight: 500,
          padding: '0 4px',
          minWidth: '44px',
          minHeight: '44px',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          gap: '4px',
        }}>
          <svg width="10" height="16" viewBox="0 0 10 16" fill="none">
            <path d="M8.5 1L1.5 8L8.5 15" stroke="var(--blue)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"/>
          </svg>
          <span className="chat-back-label">{tr('Back')}</span>
        </button>

        {/* Avatar — real photo or initials. A family thread has three people in
            it, so one person's face at the top would be a lie; it gets the group
            mark instead. */}
        {isFamilyThread ? (
          <div className="chat-avatar" style={{ width: '44px', height: '44px', borderRadius: '50%', background: 'var(--sky-ghost)', border: '1px solid var(--sky-hairline)', display: 'flex', alignItems: 'center', justifyContent: 'center', flexShrink: 0 }}>
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>
          </div>
        ) : (
          <PersonLink userId={otherUserId} photo>
            <Avatar key={otherPhotoUrl} className="chat-avatar" name={otherName} photoUrl={otherPhotoUrl} size={44} />
          </PersonLink>
        )}

        <div style={{ flex: 1, minWidth: 0 }}>
          <p style={{ fontWeight: 600, fontSize: '16px', color: 'var(--ink)', fontFamily: SF, letterSpacing: '-0.2px', margin: 0 }}>
            {isFamilyThread ? otherName || tr('Conversation') : (
              <PersonLink userId={otherUserId}>{otherName || tr('Conversation')}</PersonLink>
            )}
            {otherContext && (
              <span style={{ fontWeight: 400, color: 'var(--ink-3)' }}> ({otherContext})</span>
            )}
          </p>
          {trustLevel && lock !== 'closed' && (
            <Link to={`/trust/${otherUserId}`} className="chat-trust-pill" style={{ textDecoration: 'none', display: 'inline-flex', alignItems: 'center', gap: '6px', marginTop: '4px', background: 'var(--slate-tint)', padding: '3px 10px', borderRadius: '9999px' }}>
              <span style={{ width: '7px', height: '7px', borderRadius: '50%', background: 'var(--ink-slate)', flexShrink: 0 }} />
              <span style={{ fontSize: 'var(--text-xs)', fontWeight: 600, color: 'var(--ink-slate)' }}>
                {(TRUST_LABELS[trustLevel] || trustLevel.replace(/_/g, ' '))}{otherTrustScore != null ? ' · ' + tr('Trust {score}', { score: otherTrustScore }) : ''}
              </span>
            </Link>
          )}
        </div>

        {otherUserId && <button
          className="chat-report"
          onClick={() => { setShowReport(r => !r); setReportMsg(''); }}
          style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', background: 'transparent', border: '1px solid var(--border)', borderRadius: '9999px', padding: '6px 14px', minHeight: '44px', cursor: 'pointer', fontFamily: SFText, fontWeight: 500 }}
        >
          {tr('Report')}
        </button>}
      </header>

      {/* Family thread: everyone reads the same notes — say so plainly. */}
      {isFamilyThread && (
        <div className="chat-row" style={{ background: 'var(--sky-ghost)', borderBottom: '1px solid var(--sky-hairline)', padding: '12px 20px', display: 'flex', alignItems: 'center', gap: '10px' }}>
          <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" style={{ flexShrink: 0 }} aria-hidden="true"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>
          <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', fontWeight: 500, fontFamily: SFText, margin: 0 }}>
            {tr('Family updates: the elder, the helper and the family all read the same notes.')}
          </p>
        </div>
      )}

      {/* One consolidated trust hint (replaces the two stacked strips) */}
      {!isFamilyThread && trustLevel && lock !== 'closed' && (
        <div className="chat-row" style={{ background: 'var(--sky-ghost)', borderBottom: '1px solid var(--sky-hairline)', padding: '12px 20px', display: 'flex', alignItems: 'center', gap: '10px' }}>
          <TrustShell size={18} color="var(--trust-gold)" style={{ flexShrink: 0 }} aria-hidden="true" />
          <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', fontWeight: 500, fontFamily: SFText, margin: 0 }}>
            {banner ? banner.text : tr("You're at the {stage} stage with {otherName}.", { stage: TRUST_LABELS[trustLevel] || trustLevel.replace(/_/g, ' '), otherName })}
          </p>
        </div>
      )}

      {/* Report panel */}
      {showReport && (
        <div className="chat-row" style={{
          background: 'var(--red-wash-2)',
          borderBottom: '1px solid var(--red-line)',
          padding: '16px 20px',
        }}>
          <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--red-mid)', marginBottom: '12px', fontFamily: SF }}>
            {tr('Report {otherName}', { otherName })}
          </p>
          <form onSubmit={submitReport} style={{ display: 'flex', flexDirection: 'column', gap: '10px' }}>
            <select
              aria-label={tr('Reason')}
              value={reportForm.reason}
              onChange={e => setReportForm(f => ({ ...f, reason: e.target.value }))}
              className="field"
              style={{ borderColor: 'var(--red-line)' }}
            >
              <option value="Inappropriate Behavior">{tr('Inappropriate Behavior')}</option>
              <option value="Spam">{tr('Spam')}</option>
              <option value="Safety Concern">{tr('Safety Concern')}</option>
              <option value="Other">{tr('Other')}</option>
            </select>
            <textarea
              value={reportForm.description}
              onChange={e => setReportForm(f => ({ ...f, description: e.target.value }))}
              aria-label={tr('Describe what happened (optional)...')}
              placeholder={tr('Describe what happened (optional)...')}
              rows={2}
              className="field"
              style={{ borderColor: 'var(--red-line)', resize: 'none' }}
            />
            {reportMsg && (
              <p role="alert" style={{ fontSize: 'var(--text-sm)', color: reportMsg === tr('Report submitted. Thank you.') ? 'var(--blue-deep)' : 'var(--red-mid)' }}>
                {reportMsg}
              </p>
            )}
            <div style={{ display: 'flex', gap: '8px' }}>
              <button
                type="submit"
                disabled={reporting}
                className="btn-danger"
                style={{ fontSize: 'var(--text-sm)', padding: '7px 16px' }}
              >
                {reporting ? tr('Submitting...') : tr('Submit Report')}
              </button>
              <button type="button" onClick={() => setShowReport(false)} className="ghost-btn">
                {tr('Cancel')}
              </button>
            </div>
          </form>
          {!isFamilyThread && (
            <BlockButton personId={otherUserId} name={otherName} onBlocked={() => navigate('/messages', { replace: true })} style={{ marginTop: '8px', padding: '8px 0' }} />
          )}
        </div>
      )}

      {/* Messages list */}
      <main ref={listRef} onScroll={e => {
        const { scrollHeight, scrollTop, clientHeight } = e.currentTarget;
        nearEnd.current = scrollHeight - scrollTop - clientHeight < NEAR_END_PX;
      }} className="chat-row" style={{
        flex: 1,
        overflowY: 'auto',
        padding: '20px 20px',
        display: 'flex',
        flexDirection: 'column',
        gap: '4px',
        background: 'var(--canvas)',
      }}>
        {messages.length === 0 && !lock && failed && <LoadFailed onRetry={() => setAttempt(n => n + 1)} style={{ marginTop: '40px' }} />}
        {messages.length === 0 && !lock && !failed && loadState === 'loading' && (
          <p style={{ textAlign: 'center', marginTop: '64px', color: 'var(--ink-slate)' }}>{tr('Loading…')}</p>
        )}
        {messages.length === 0 && (lock || (loadState === 'ready' && !failed)) && (
          <div style={{ textAlign: 'center', marginTop: '64px' }}>
            {isFamilyThread ? (
              <div style={{ width: '80px', height: '80px', borderRadius: '50%', background: 'var(--sky-ghost)', border: '1px solid var(--sky-hairline)', display: 'flex', alignItems: 'center', justifyContent: 'center', margin: '0 auto 20px' }}>
                <svg width="36" height="36" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>
              </div>
            ) : (
              <div style={{ display: 'flex', justifyContent: 'center', marginBottom: '20px' }}>
                <PersonLink userId={otherUserId} photo><Avatar key={otherPhotoUrl} name={otherName} photoUrl={otherPhotoUrl} size={80} /></PersonLink>
              </div>
            )}
            <p style={{ fontWeight: 600, fontSize: '17px', color: 'var(--ink)', marginBottom: '6px', fontFamily: SF }}>
              <PersonLink userId={!isFamilyThread && otherUserId}>{otherName}</PersonLink>
            </p>
            {!lock && (
              <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-4)' }}>{tr('No messages yet. Send the first message to {otherName}.', { otherName })}</p>
            )}
          </div>
        )}

        {messages.length > 0 && total > messages.length && (
          <button type="button" className="ghost-btn" onClick={showEarlier} disabled={loadingEarlier}
            style={{ alignSelf: 'center', minHeight: '44px', flexShrink: 0 }}>
            {loadingEarlier ? tr('Loading…') : tr('Show earlier messages')}
          </button>
        )}

        {messages.map((m, idx) => {
          // Guardian mode: a message I wrote for my parent is still mine on my
          // own screen, even though it was sent from their seat.
          const isMe = m.senderId === myUserId || m.actedByUserId === myUserId;
          const prevMsg = messages[idx - 1];
          const showDateSep = !prevMsg || parseServerDate(m.createdAt)?.toDateString() !== parseServerDate(prevMsg.createdAt)?.toDateString();
          // Group style (family thread): name the speaker above their bubble,
          // WhatsApp-group style, whenever the speaker changes.
          const groupName = isFamilyThread && !isMe ? (m.senderLabel || m.senderName) : null;
          const showGroupName = groupName && (!prevMsg || prevMsg.senderId !== m.senderId);
          // Whose face sits beside this bubble. A family thread has several
          // speakers, so it must come from the message itself — painting the
          // one helper's photo on every bubble is what made the same picture
          // repeat down the screen. A private chat has exactly one other
          // person, so the conversation-level photo is right there.
          const bubblePhotoUrl = isFamilyThread ? (m.senderPhotoUrl || null) : otherPhotoUrl;
          const bubbleName = isFamilyThread ? (m.senderName || '') : otherName;

          return (
            <div key={m.id}>
              {/* Guardian mode: this rides on the message itself, from the server,
                  so who really wrote it survives a refresh and cannot be dropped. */}
              {m.actedByName && (
                <p style={{
                  fontSize: '13px', fontWeight: 600, color: 'var(--gold-deep)', fontFamily: SFText,
                  margin: '10px 0 2px', textAlign: isMe ? 'right' : 'left',
                  padding: isMe ? '0 14px 0 0' : '0 0 0 14px',
                }}>
                  {m.actedByUserId === myUserId
                    ? (m.senderName ? tr('You, writing for {name}', { name: m.senderName }) : tr('You, writing for them'))
                    : (m.senderName ? tr('{actor}, writing for {name}', { actor: m.actedByName, name: m.senderName }) : tr('{actor}, writing for them', { actor: m.actedByName }))}
                </p>
              )}
              {showGroupName && (
                <p style={{ fontSize: '13px', fontWeight: 600, color: 'var(--blue-deep)', fontFamily: SFText, margin: '10px 0 2px 14px' }}>
                  <PersonLink userId={m.senderId}>{groupName}</PersonLink>
                </p>
              )}
              {showDateSep && (
                <div style={{ textAlign: 'center', margin: '16px 0 8px' }}>
                  <span style={{
                    fontSize: 'var(--text-xs)',
                    color: 'var(--ink-4)',
                    fontFamily: SFText,
                    fontWeight: 500,
                  }}>
                    {parseServerDate(m.createdAt)?.toLocaleDateString(dateLocale(), { weekday: 'long', month: 'short', day: 'numeric' })}
                  </span>
                </div>
              )}
              <div style={{
                display: 'flex',
                justifyContent: isMe ? 'flex-end' : 'flex-start',
                alignItems: 'flex-end',
                gap: '8px',
                marginBottom: '2px',
              }}>
                {!isMe && <PersonLink userId={m.senderId} photo><Avatar name={bubbleName} photoUrl={bubblePhotoUrl} size={28} /></PersonLink>}
                <div style={{
                  maxWidth: 'min(68%, 560px)',
                  padding: '10px 14px',
                  borderRadius: isMe ? '18px 18px 4px 18px' : '18px 18px 18px 4px',
                  // Own bubble = pale blue tint with dark ink, the same as the app.
                  // White on the action blue measured 2.81:1; a message is body
                  // text, not a button, so the button-label waiver does not cover it.
                  background: isMe ? 'var(--blue-tint)' : 'var(--bubble-in)',
                  color: 'var(--ink)',
                }}>
                  <p style={{ fontSize: '16px', lineHeight: 1.45, fontFamily: SFText, whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' }}>{m.content}</p>
                  <p style={{
                    fontSize: '13px',
                    marginTop: '4px',
                    color: 'var(--ink-3)',
                  }}>
                    {fmtTime(m.createdAt)}{isMe && m.seenAt && ' · ' + tr('Seen')}
                  </p>
                </div>
              </div>
            </div>
          );
        })}
        <div ref={bottomRef} />
      </main>

      {lock && (
        <div className="chat-row" style={{
          background: 'var(--amber-wash)', borderTop: '1px solid var(--gold-line)',
          padding: '16px 20px', textAlign: 'center',
        }}>
          <p style={{ fontSize: '16px', color: 'var(--amber-deep)', fontFamily: SFText, margin: 0 }}>
            {lock === 'gone' && tr('This friendship is not here any more.')}
            {lock === 'closed' && tr('This chat is closed right now.')}
            {lock === 'paused' && tr('You two are on a break. Messages are paused.')}
            {lock === 'trust' && tr("You're connected. Messages unlock at the next trust step.")}
          </p>
          <div style={{ marginTop: '12px' }}>
            {lock === 'paused' && <ResumeButton connectionId={connectionId} onResumed={loadFriendship} />}
            {lock === 'trust' && (
              <Link to="/dashboard" className="ghost-btn" style={{ minHeight: '44px', display: 'inline-flex', alignItems: 'center', textDecoration: 'none' }}>
                {tr('Go to Dashboard')}
              </Link>
            )}
          </div>
        </div>
      )}

      {!lock && <form onSubmit={send} className="chat-row" style={{
        background: 'var(--canvas)',
        borderTop: '1px solid var(--border)',
        padding: '12px 16px',
        display: 'flex',
        gap: '10px',
        alignItems: 'flex-end',
      }}>
        <div style={{ flex: 1, display: 'flex', flexDirection: 'column' }}>
          <textarea
            aria-label={tr('Message')}
            value={text}
            onChange={e => { const typed = e.target.value; setText(() => typed); }}
            maxLength={MESSAGE_LIMIT}
            onKeyDown={(e) => {
              // Enter that finishes a word in a typing helper (Tamil, for one) is not Send.
              if (e.nativeEvent.isComposing || e.keyCode === 229) return;
              if (e.key === 'Enter' && !e.shiftKey) {
                e.preventDefault();
                if (text.trim() && !sending) send(e);
              }
            }}
            placeholder={tr('Type a message…')}
            rows={2}
            className="field"
            style={{
              flex: 1,
              borderRadius: '18px',
              padding: '10px 18px',
              background: 'var(--canvas)',
              border: '1.5px solid var(--border)',
              fontSize: '16px',
              fontFamily: SFText,
              color: 'var(--ink)',
              resize: 'none',
            }}
          />
          {text.length >= MESSAGE_LIMIT && (
            <span role="status" style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', marginTop: '4px', paddingLeft: '4px' }}>
              {tr('This message is full. Send it, then write the rest in a new one.')}
            </span>
          )}
          <span className="chat-kbd-hint" style={{ fontSize: '13px', color: 'var(--ink-4)', marginTop: '4px', paddingLeft: '4px' }}>
            {tr('Enter to send · Shift+Enter for new line')}
          </span>
        </div>
        <button
          type="submit"
          disabled={sending || !text.trim()}
          title={tr('Send message (Enter)')}
          aria-label={tr('Send message')}
          className="chat-send-btn"
          style={{
            background: text.trim() ? 'var(--blue)' : 'var(--border)',
            color: '#fff',
            border: 'none',
            borderRadius: '50%',
            width: '44px',
            height: '44px',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            cursor: text.trim() ? 'pointer' : 'not-allowed',
            transition: 'background 0.15s',
            flexShrink: 0,
            marginBottom: '20px',
            fontSize: '16px',
          }}
        >
          {sent ? (
            <svg width="14" height="14" viewBox="0 0 12 10" fill="none">
              <path d="M1 5L4 8L11 1" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"/>
            </svg>
          ) : (
            <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
              <line x1="12" y1="19" x2="12" y2="5"/><polyline points="5 12 12 5 19 12"/>
            </svg>
          )}
        </button>
      </form>}
      <LeaveDialog isWriting={isWriting} />
     </div>
    </div>
  );
}
