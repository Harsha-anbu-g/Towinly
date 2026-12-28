import { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import NavBar from '../components/NavBar';
import PersonLink from '../components/PersonLink';
import BlurFade from '../components/magic/BlurFade';
import ConfirmDialog from '../components/ConfirmDialog';
import {
  listFamilyLinks,
  openFamilyChat,
  requestFamilyLink,
  respondToFamilyInvite,
  respondToPowerRequest,
  removeFamilyLink,
  choosePrimaryContact,
} from '../api/family';
import { listMyConnections } from '../api/connections';
import { useToast } from '../context/useToast';
import LoadFailed from '../components/LoadFailed';
import SmoothInput from '../components/SmoothInput';
import SegmentedTabs from '../components/SegmentedTabs';
import DelegatedPowerToggle from '../components/DelegatedPowerToggle';
import { POWERS } from '../components/familyPowers';
import { SHARING_GIVES } from '../components/sharingGives';
import FamilyShareToggle from '../components/FamilyShareToggle';
import Avatar from '../components/ui/Avatar';
import { tr } from '../i18n';
import Spoken from '../components/Spoken';
import { useWide } from '../lib/useWide';

const SF = `-apple-system, 'SF Pro Display', system-ui, sans-serif`;
const SFText = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;

const FAMILY_MAX = 5;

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

// The two Controls sections: a plain label over each list, quieter than the
// page heading.
const controlsH = {
  fontSize: '17px',
  fontWeight: 600,
  color: 'var(--ink)',
  fontFamily: SF,
  margin: '0 0 10px',
};

// embedded: rendered inside the elder dashboard's My Family tab panel — the
// dashboard supplies the page shell (NavBar, width, padding), so this renders
// content only. Standalone /family keeps its own shell for direct links.
export default function MyFamily({ embedded = false }) {
  const wide = useWide();
  const { toast } = useToast();
  const [family, setFamily] = useState({ activeLinks: [], incomingRequests: [], outgoingRequests: [] });
  const [loaded, setLoaded] = useState(false);
  const [linksKnown, setLinksKnown] = useState(false);
  const [showAddForm, setShowAddForm] = useState(false);
  const [form, setForm] = useState({ identifier: '', relationship: '' });
  const [sending, setSending] = useState(false);
  const [formMsg, setFormMsg] = useState('');
  const [busyId, setBusyId] = useState(null);
  const [chatBusyId, setChatBusyId] = useState(null);
  const navigate = useNavigate();
  const [pendingRemove, setPendingRemove] = useState(null);
  const [removing, setRemoving] = useState(false);
  // The whole page is three plain areas now — Controls, My family, How it works —
  // instead of one long scroll (user call 2026-07-21). Lands on Controls by
  // default (user call 2026-07-26).
  const [tab, setTab] = useState('controls');
  // Controls: the two things family can be given — seeing, and doing.
  // They were on separate screens, which made it look like only one existed
  // (user call 2026-07-20).
  const [connections, setConnections] = useState([]);
  const [failed, setFailed] = useState({ links: false, connections: false });

  const load = useCallback(() => {
    return Promise.all([
      listFamilyLinks()
        .then(r => { setFamily(r); setLinksKnown(true); setFailed(f => ({ ...f, links: false })); })
        .catch(() => setFailed(f => ({ ...f, links: true }))),
      // My own friendships — each one carries its own Watching switch.
      // FAMILY-type connections are the family chats themselves (e.g. with a
      // daughter), not friendships to share, so they get no switch here.
      listMyConnections()
        // Helper friendships only: friends who just chat (PEER) have no trust
        // journey for family to follow, so there is nothing to share.
        .then(r => {
          setConnections((r || []).filter(c => c.status === 'ACTIVE' && c.type !== 'FAMILY' && c.type !== 'PEER'));
          setFailed(f => ({ ...f, connections: false }));
        })
        .catch(() => setFailed(f => ({ ...f, connections: true }))),
    ]).finally(() => setLoaded(true));
  }, []);

  useEffect(() => { load(); }, [load]);

  // Open (or reopen) the private chat with a family member. The family link is the
  // only permission; the server checks it and returns the conversation to open.
  const messageMember = async (l) => {
    if (chatBusyId) return;
    setChatBusyId(l.id);
    try {
      const r = await openFamilyChat(l.otherUserId);
      navigate(`/messages/${r}`);
    } catch (err) {
      toast.error(err?.response?.data?.message || tr('Could not open the chat. Please try again.'));
      setChatBusyId(null);
    }
  };

  const asElder = (rows) => (rows || []).filter(l => l.iAmElder);
  const active = asElder(family.activeLinks);
  const incoming = asElder(family.incomingRequests);
  const outgoing = asElder(family.outgoingRequests);
  // Consent flow: open asks from family members, flattened across active links.
  // Each one becomes an approval card on the My family tab.
  const powerAsks = active.flatMap(l =>
    (l.pendingPowerRequests || []).map(r => ({ ...r, link: l })));
  // The backend cap counts everyone already linked plus every open request.
  const seatCount = active.length + incoming.length + outgoing.length;
  const canAdd = seatCount < FAMILY_MAX;

  async function sendRequest(e) {
    e.preventDefault();
    setSending(true); setFormMsg('');
    try {
      await requestFamilyLink({
        identifier: form.identifier.trim(),
        relationship: form.relationship.trim(),
        side: 'family',
      });
      setForm({ identifier: '', relationship: '' });
      setShowAddForm(false);
      toast.success(tr('Request sent. It becomes a family link when they accept.'));
      await load();
    } catch (err) {
      setFormMsg(err?.response?.data?.message || tr('Could not send the request. Please try again.'));
    } finally { setSending(false); }
  }

  async function respond(id, accept) {
    setBusyId(id);
    try {
      await respondToFamilyInvite(id, { accept });
      toast.success(accept ? tr('They are now part of your family here.') : tr('Request declined.'));
      await load();
    } catch (err) {
      toast.error(err?.response?.data?.message || tr('Something went wrong. Please try again.'));
    } finally { setBusyId(null); }
  }

  async function respondToAsk(id, accept) {
    setBusyId(id);
    try {
      await respondToPowerRequest(id, { accept });
      toast.success(accept ? tr('Done. They can do this for you now.') : tr('Okay. Nothing changes.'));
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

  async function removeLink(id) {
    setRemoving(true);
    try {
      await removeFamilyLink(id);
      setPendingRemove(null);
      toast.success(tr('Removed from your family.'));
      await load();
    } catch (err) {
      toast.error(err?.response?.data?.message || tr('Could not remove them. Please try again.'));
    } finally { setRemoving(false); }
  }

  async function makePrimary(id) {
    setBusyId(id);
    try {
      await choosePrimaryContact(id);
      toast.success(tr('Main contact updated.'));
      await load();
    } catch (err) {
      toast.error(err?.response?.data?.message || tr('Could not change your main contact. Please try again.'));
    } finally { setBusyId(null); }
  }

  const f = (key) => ({ value: form[key], onChange: e => setForm(p => ({ ...p, [key]: e.target.value })) });

  const mainButton = (l) => !l.isPrimary && (
    <button onClick={() => makePrimary(l.id)} disabled={busyId === l.id} style={{ ...ghostBtn, flex: 1, color: 'var(--gold-deep)', borderColor: 'var(--gold-line)' }}>
      {tr('Make main contact')}
    </button>
  );

  return (
    <div style={embedded ? { fontFamily: SFText } : { minHeight: '100svh', background: 'var(--surface-pearl)', fontFamily: SFText }}>
      {!embedded && <NavBar />}

      <div className={embedded ? undefined : 'page'}>

        <BlurFade delay={2}>
          <h1 className="page-title">
            {tr('My Family')}
            {linksKnown && (
              <span style={{ fontSize: '16px', fontWeight: 400, color: 'var(--ink-3)', marginLeft: '8px' }}>
                ({seatCount}/{FAMILY_MAX})
              </span>
            )}
          </h1>
        </BlurFade>

        {/* One page, three plain areas — Controls (what family may see and do),
            My family (who they are), and How it works (the promises). It was one
            long scroll before (user call 2026-07-21). Tab order is the user's;
            the family list is the landing so a first visit isn't an empty tab. */}
        <div style={{ margin: '18px 0 0' }}>
          <SegmentedTabs
            segments={[
              { id: 'controls', label: tr('Controls') },
              { id: 'members', label: tr('My family'), count: incoming.length + powerAsks.length, notify: incoming.length + powerAsks.length > 0 },
              { id: 'how', label: tr('How it works') },
            ]}
            value={tab}
            onChange={setTab}
            label={tr('Your family: controls, who they are, and how it works')}
          />
        </div>

        {/* How it works — the plain-words promises. */}
        {tab === 'how' && (
        <BlurFade delay={3}>
          <div className="wide-card" style={{ ...cardStyle, padding: '24px', marginTop: '18px' }}>
            <div className="wide-in">
            <div className="wide-a">
            <h2 style={{ ...sectionH, fontSize: 'var(--text-lg)', marginBottom: '12px' }}>{tr('How family works here')}</h2>
            <ul style={{ margin: 0, padding: '0 0 0 20px', display: 'flex', flexDirection: 'column', gap: '8px' }}>
              <li style={{ fontSize: '16px', color: 'var(--ink-slate)', lineHeight: 1.5 }}>{tr("Your family can see you're safe.")}</li>
              <li style={{ fontSize: '16px', color: 'var(--ink-slate)', lineHeight: 1.5 }}>{tr('They only see the friendships you choose to share.')}</li>
              <li style={{ fontSize: '16px', color: 'var(--ink-slate)', lineHeight: 1.5 }}>{tr('They can only do something for you if you ask them to, and their name is always on it.')}</li>
              <li style={{ fontSize: '16px', color: 'var(--ink-slate)', lineHeight: 1.5 }}>{tr('You can remove anyone at any time.')}</li>
            </ul>
            </div>
            <div className="wide-b">
            <p style={{ fontSize: '16px', color: 'var(--gold-deep)', fontWeight: 600, margin: '14px 0 0' }}>
              {tr('Family connected gives you +1 trust point: one point total, however many family members you add (up to 5 people).')}
            </p>
            </div>
            </div>
          </div>
        </BlurFade>
        )}

        {/* ── My family: who's linked, who's asked, and adding more ─────────── */}
        {tab === 'members' && (
        <>
        <BlurFade delay={3}>
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: '10px', margin: '18px 0 16px' }}>
            <h2 style={{ ...sectionH, fontSize: 'var(--text-lg)' }}>{tr('People in your family')}</h2>
            {canAdd && !showAddForm && (
              <button onClick={() => { setShowAddForm(true); setFormMsg(''); }} style={{ ...fillBtn, whiteSpace: 'nowrap', flexShrink: 0 }}>
                {tr('+ Add a family member')}
              </button>
            )}
          </div>
        </BlurFade>

        {!canAdd && (
          <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: '0 0 16px' }}>
            {tr("You've reached the limit of {FAMILY_MAX} family members, counting open requests. Remove someone or cancel a request to add another person.", { FAMILY_MAX })}
          </p>
        )}

        {/* Add form */}
        {showAddForm && (
          <div style={cardStyle}>
            <p style={{ fontSize: 'var(--text-lg)', fontWeight: 600, color: 'var(--ink)', fontFamily: SF, marginBottom: '6px' }}>
              {tr('Add a family member')}
            </p>
            <p style={{ fontSize: '16px', color: 'var(--ink-3)', marginBottom: '18px', lineHeight: 1.5 }}>
              {tr('Type their exact Towinly username, email or phone. They must say yes before anything is shared.')}
            </p>
            <form onSubmit={sendRequest} style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
              <div className="fields">
              <div>
                <label htmlFor="family-identifier" style={{ display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>
                  {tr('Username, email or phone')}
                </label>
                <SmoothInput id="family-identifier" {...f('identifier')} className="field" placeholder={tr('Exactly as they use it on Towinly')} required />
              </div>
              <div>
                <label htmlFor="family-relationship" style={{ display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>
                  {tr('Relationship')}
                </label>
                <SmoothInput id="family-relationship" {...f('relationship')} className="field" placeholder={tr('Daughter, Son, Niece…')} />
              </div>
              </div>
              {formMsg && (
                <p role="alert" className="danger-text" style={{ fontSize: 'var(--text-sm)', fontWeight: 500, margin: 0 }}>{formMsg}</p>
              )}
              <div className="btn-row" style={{ display: 'flex', gap: '10px' }}>
                <button type="submit" disabled={sending} style={{ ...fillBtn, flex: 1, fontSize: '16px' }}>
                  {sending ? tr('Sending…') : tr('Send request')}
                </button>
                <button type="button" onClick={() => { setShowAddForm(false); setFormMsg(''); }} style={{ ...ghostBtn, flex: 1, fontSize: '16px' }}>
                  {tr('Cancel')}
                </button>
              </div>
            </form>
          </div>
        )}

        {/* Consent flow: a family member asked for a power. The card explains a
            yes in the same words the Controls switch uses, so saying yes here
            and flipping the switch there are visibly the same decision. */}
        {powerAsks.length > 0 && (
          <BlurFade delay={4}>
            <div style={{ margin: '8px 0 16px' }}>
              <h2 style={{ ...sectionH, fontSize: 'var(--text-lg)', marginBottom: '12px' }}>{tr("They're asking you")}</h2>
              <div className="rows">
              {powerAsks.map(a => {
                const p = POWERS.find(x => x.key === a.power);
                const name = a.link.otherUserName;
                return (
                  <div key={a.id} className="req" style={cardStyle}>
                    <div className="req-who" style={{ display: 'flex', alignItems: 'center', gap: '14px' }}>
                      <PersonLink userId={a.link.otherUserId} photo><Avatar name={name} size={48} /></PersonLink>
                      <div style={{ flex: 1, minWidth: 0 }}>
                        <p style={{ fontSize: 'var(--text-base)', fontWeight: 600, color: 'var(--ink)', fontFamily: SF, margin: 0 }}>
                          <PersonLink userId={a.link.otherUserId}>{tr('{name} asks:', { name })}</PersonLink>{' '}{p ? p.title.toLowerCase() : tr('a new power')}
                        </p>
                        <p style={{ fontSize: '16px', color: 'var(--ink-3)', margin: '2px 0 0', lineHeight: 1.5 }}>
                          {p ? tr('If you say yes: {on}', { on: p.on(name) }) + ' ' : ''}
                          {tr("It's your choice, and you can turn it off again any time.")}
                        </p>
                      </div>
                    </div>
                    <div className="btn-row" style={{ display: 'flex', gap: '10px', marginTop: '14px' }}>
                      <button
                        onClick={() => respondToAsk(a.id, true)}
                        disabled={busyId === a.id}
                        style={{
                          ...ghostBtn, flex: 1,
                          color: 'var(--blue-deep)', borderColor: 'var(--blue-soft)',
                        }}
                      >
                        {tr('Yes')}
                      </button>
                      <button onClick={() => respondToAsk(a.id, false)} disabled={busyId === a.id} style={{ ...ghostBtn, flex: 1 }}>
                        {tr('Not now')}
                      </button>
                    </div>
                  </div>
                );
              })}
              </div>
            </div>
          </BlurFade>
        )}

        {/* Incoming requests */}
        {incoming.length > 0 && (
          <BlurFade delay={4}>
            <div style={{ margin: '8px 0 16px' }}>
              <h2 style={{ ...sectionH, fontSize: 'var(--text-lg)', marginBottom: '12px' }}>{tr('They want to join your family')}</h2>
              <div className="rows">
              {incoming.map(r => (
                <div key={r.id} className="req" style={cardStyle}>
                  <div className="req-who" style={{ display: 'flex', alignItems: 'center', gap: '14px' }}>
                    <PersonLink userId={r.otherUserId} photo><Avatar name={r.otherUserName} size={48} /></PersonLink>
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <p style={{ fontSize: 'var(--text-base)', fontWeight: 600, color: 'var(--ink)', fontFamily: SF, margin: 0 }}><PersonLink userId={r.otherUserId}>{r.otherUserName}</PersonLink></p>
                      <p style={{ fontSize: '16px', color: 'var(--ink-3)', margin: '2px 0 0', lineHeight: 1.5 }}>
                        {r.relationship ? `${r.relationship} · ` : ''}{tr("wants to join as your family. It's your choice.")}
                      </p>
                    </div>
                  </div>
                  <div className="btn-row" style={{ display: 'flex', gap: '10px', marginTop: '14px' }}>
                    <button
                      onClick={() => respond(r.id, true)}
                      disabled={busyId === r.id}
                      style={{
                        ...ghostBtn, flex: 1,
                        color: 'var(--blue-deep)', borderColor: 'var(--blue-soft)',
                      }}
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

        {/* Outgoing requests */}
        {outgoing.length > 0 && (
          <BlurFade delay={4}>
            <div style={{ margin: '8px 0 16px' }}>
              <h2 style={{ ...sectionH, fontSize: 'var(--text-lg)', marginBottom: '12px' }}>{tr('Requests you sent')}</h2>
              <div className="rows">
              {outgoing.map(r => (
                <div key={r.id} className="req" style={cardStyle}>
                  <div className="req-who" style={{ display: 'flex', alignItems: 'center', gap: '14px' }}>
                    <PersonLink userId={r.otherUserId} photo><Avatar name={r.otherUserName} size={48} /></PersonLink>
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <p style={{ fontSize: 'var(--text-base)', fontWeight: 600, color: 'var(--ink)', fontFamily: SF, margin: 0 }}><PersonLink userId={r.otherUserId}>{r.otherUserName}</PersonLink></p>
                      {r.relationship && (
                        <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: '2px 0 0' }}>{r.relationship}</p>
                      )}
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

        {/* Family list */}
        <BlurFade delay={5}>
          <div>
            {loaded && failed.links && active.length === 0 && <LoadFailed onRetry={load} />}
            {loaded && !failed.links && active.length === 0 && (
              <div className="empty" style={{ ...cardStyle, padding: '40px 24px', textAlign: 'center' }}>
                <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px', fontFamily: SF }}>
                  {tr('No family linked yet')}
                </p>
                <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: 0 }}>
                  {tr("Add up to {FAMILY_MAX} people. Each one must accept before they're linked to you.", { FAMILY_MAX })}
                </p>
              </div>
            )}

            <div className="rows">
            {active.map(l => (
              <div key={l.id} className="req" style={cardStyle}>
                <div className="req-who" style={{ display: 'flex', alignItems: 'center', gap: '14px' }}>
                  <PersonLink userId={l.otherUserId} photo><Avatar name={l.otherUserName} size={52} /></PersonLink>
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <p style={{ fontSize: 'var(--text-base)', fontWeight: 600, color: 'var(--ink)', fontFamily: SF, margin: 0 }}>
                      <PersonLink userId={l.otherUserId}>{l.otherUserName}</PersonLink>
                    </p>
                    <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', margin: '2px 0 0' }}>
                      {l.relationship || tr('Family member')}
                    </p>
                  </div>
                  {l.isPrimary && (
                    <span style={{
                      fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--gold-deep)',
                      background: 'var(--gold-wash)', border: '1px solid var(--gold-line)',
                      borderRadius: '9999px', padding: '6px 14px', whiteSpace: 'nowrap', flexShrink: 0,
                    }}>
                      {tr('Main contact')}
                    </span>
                  )}
                </div>
                <div className="btn-fit" style={{ display: 'flex', gap: '10px', marginTop: '14px' }}>
                  {wide && mainButton(l)}
                  <button
                    onClick={() => messageMember(l)}
                    disabled={chatBusyId === l.id}
                    style={{
                      flex: 1, display: 'inline-flex', alignItems: 'center', justifyContent: 'center', gap: '8px',
                      minHeight: '44px', padding: '9px 16px', background: 'var(--blue)', color: '#fff',
                      border: 'none', borderRadius: '9999px', cursor: chatBusyId === l.id ? 'default' : 'pointer',
                      fontSize: 'var(--text-sm)', fontWeight: 600, fontFamily: SF, opacity: chatBusyId === l.id ? 0.6 : 1,
                    }}
                  >
                    <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor"
                      strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" style={{ flexShrink: 0 }}>
                      <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z" />
                    </svg>
                    {chatBusyId === l.id ? tr('Opening…') : tr('Message')}
                  </button>
                  {!wide && mainButton(l)}
                  <button onClick={() => setPendingRemove(l)} style={{ ...ghostBtn, flex: 1, color: 'var(--danger-ink)' }}>
                    <Spoken words={`${tr('Remove')}, ${l.otherUserName}`}>
                      {tr('Remove')}
                    </Spoken>
                  </button>
                </div>
              </div>
            ))}
            </div>
          </div>
        </BlurFade>
        </>
        )}

        {/* ── Controls: what family may see and do. Sharing and Act for me
            sit one after the other as two short sections. ────────────────── */}
        {tab === 'controls' && (
          <BlurFade delay={3}>
            {!loaded ? (
              <p style={{ color: 'var(--ink-slate)', marginTop: '18px' }}>{tr('Loading…')}</p>
            ) : failed.links && active.length === 0 ? (
              <LoadFailed onRetry={load} style={{ marginTop: '18px' }} />
            ) : active.length === 0 ? (
              <div className="empty" style={{ ...cardStyle, padding: '32px 24px', textAlign: 'center', marginTop: '18px' }}>
                <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px', fontFamily: SF }}>
                  {tr('Add a family member first')}
                </p>
                <p style={{ fontSize: '16px', color: 'var(--ink-3)', margin: 0, lineHeight: 1.5 }}>
                  {tr('Once someone is in your family, you choose here what they can see and what they can do for you. Everything starts off.')}
                </p>
              </div>
            ) : (
            <div style={{ marginTop: '18px' }}>
              <p style={{ fontSize: '16px', color: 'var(--ink-3)', margin: '0 0 14px', lineHeight: 1.5 }}>
                {tr('Sharing is what your family can see. Act for me is what they can do. Both start off, and only you can change them.')}
              </p>

              {/* Two short sections, one after the other. They were a fourth
                  row of tabs under the dashboard's and this page's own
                  (UI/UX audit 2026-11-17: four stacked tab rows). */}
              <div className="cols">
              <section aria-labelledby="family-sharing">
                <h2 id="family-sharing" style={controlsH}>{tr('Sharing')}</h2>
                  {failed.connections && connections.length === 0 ? (
                    <LoadFailed onRetry={load} />
                  ) : connections.length === 0 ? (
                    <div className="empty" style={{ ...cardStyle, padding: '32px 24px', textAlign: 'center' }}>
                      <p style={{ fontSize: '16px', color: 'var(--ink-3)', margin: 0, lineHeight: 1.5 }}>
                        {tr('You have no friendships yet. Once you do, you choose here which ones your family can see.')}
                      </p>
                    </div>
                  ) : (
                    <div style={cardStyle}>
                      <p style={{ fontSize: '16px', color: 'var(--ink-3)', margin: '0 0 8px', lineHeight: 1.5 }}>
                        {tr('Everyone in your family gets the friendships you turn on here. On a shared friendship they can:')}
                      </p>
                      {/* The detail list folds away (redesign 2026-11-15: this tab
                          was a wall of text above the switches). What a switch
                          does and how to undo it stay on screen either side of it:
                          this is a data-sharing control. */}
                      <details style={{ margin: '0 0 12px' }}>
                        <summary style={{ fontSize: '16px', fontWeight: 600, color: 'var(--blue-deep)', cursor: 'pointer', minHeight: '44px', display: 'flex', alignItems: 'center' }}>
                          {tr('What sharing gives them')}
                        </summary>
                        <ul style={{ margin: '4px 0 0', paddingLeft: '22px' }}>
                          {SHARING_GIVES.map(g => (
                            <li key={g.key} style={{ fontSize: '16px', color: 'var(--ink-3)', lineHeight: 1.5, marginBottom: '4px' }}>
                              {g.elder()}
                            </li>
                          ))}
                        </ul>
                      </details>
                      <p style={{ fontSize: '16px', color: 'var(--ink-3)', margin: '0 0 12px', lineHeight: 1.5 }}>
                        {tr('Turn a friendship off any time. Your family loses all of this straight away.')}
                      </p>
                      {connections.map((c, i) => (
                        // One row per friendship, the switch named after it.
                        <div key={c.id} style={{ padding: '12px 0', borderTop: i > 0 ? '1px solid var(--hairline)' : 'none' }}>
                          <FamilyShareToggle
                            connectionId={c.id}
                            shared={c.sharedWithFamily}
                            person={{ id: c.otherUserId, name: c.otherUserName }}
                            onSaved={(sharedWithFamily) => setConnections(list =>
                              list.map(x => (x.id === c.id ? { ...x, sharedWithFamily } : x)))}
                          />
                        </div>
                      ))}
                    </div>
                  )}
              </section>

              <section aria-labelledby="family-acting" className="beside" style={{ marginTop: '24px' }}>
                <h2 id="family-acting" style={controlsH}>{tr('Act for me')}</h2>
                  {/* Asking for help needs no shared friendship, so its switch always shows. */}
                  {!connections.some(c => c.sharedWithFamily) && (
                    <p style={{ fontSize: '16px', color: 'var(--ink-3)', margin: '0 0 12px', lineHeight: 1.5 }}>
                      {tr('Moving a friendship forward and leaving a review only work for a friendship you share with your family.')}
                    </p>
                  )}
                  {active.map(l => (
                    <div key={l.id} style={cardStyle}>
                      <p style={{ fontSize: 'var(--text-base)', fontWeight: 600, color: 'var(--ink)', fontFamily: SF, margin: 0 }}>
                        <PersonLink userId={l.otherUserId}>{l.otherUserName}</PersonLink>
                        <span style={{ fontSize: 'var(--text-sm)', fontWeight: 400, color: 'var(--ink-3)', marginLeft: '8px' }}>
                          {l.relationship || tr('Family member')}
                        </span>
                      </p>
                      <DelegatedPowerToggle
                        linkId={l.id}
                        familyName={l.otherUserName}
                        powers={l.delegatedPowers || []}
                        onSaved={updated => setFamily(prev => ({
                          ...prev,
                          activeLinks: (prev.activeLinks || []).map(x => x.id === l.id ? { ...x, ...updated } : x),
                        }))}
                      />
                    </div>
                  ))}
              </section>
              </div>
            </div>
            )}
          </BlurFade>
        )}
      </div>

      <ConfirmDialog
        open={!!pendingRemove}
        danger
        title={pendingRemove?.otherUserName ? tr('Remove {name} from your family?', { name: pendingRemove.otherUserName }) : tr('Remove this person from your family?')}
        message={tr("They will no longer see that you're safe or any friendship you shared. If they're your last family member here, your family trust point goes too. You can add them again later. They would need to accept again.")}
        confirmLabel={tr('Remove from family')}
        cancelLabel={tr('Keep')}
        loading={removing}
        onConfirm={() => pendingRemove && removeLink(pendingRemove.id)}
        onCancel={() => setPendingRemove(null)}
      />
    </div>
  );
}
