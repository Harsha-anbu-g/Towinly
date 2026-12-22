import { useCallback, useEffect, useRef, useState } from 'react';
import { LazyLoadImage } from 'react-lazy-load-image-component';
import 'react-lazy-load-image-component/src/effects/blur.css';
import { SOS_NOTICE_MS } from '../lib/sosOutcome';
import NavBar from '../components/NavBar';
import BlurFade from '../components/magic/BlurFade';
import ConfirmDialog from '../components/ConfirmDialog';

import { useSos } from '../context/useSos';
import { useToast } from '../context/useToast';
import { listEmergencyContacts, addEmergencyContact, deleteEmergencyContact } from '../api/emergency';
import LoadFailed from '../components/LoadFailed';
import SmoothInput from '../components/SmoothInput';
import Avatar from '../components/ui/Avatar';
import { tr } from '../i18n';

const SF = `-apple-system, 'SF Pro Display', system-ui, sans-serif`;
const SFText = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;

export default function EmergencyContacts() {
  const { toast } = useToast();
  const { sendNow, sending: sosSending } = useSos();
  const [contacts, setContacts] = useState([]);
  const [loadState, setLoadState] = useState('loading');
  const [form, setForm] = useState({ name: '', phone: '', relationship: '', inactivityDays: 5 });
  const [adding, setAdding] = useState(false);
  const [msg, setMsg] = useState('');
  const [sosMsg, setSosMsg] = useState('');
  const [sosSent, setSosSent] = useState(false);
  const [showAddForm, setShowAddForm] = useState(false);
  const [pendingRemove, setPendingRemove] = useState(null);
  const [removing, setRemoving] = useState(false);
  const load = useCallback(() => listEmergencyContacts()
    .then(rows => { setContacts(rows); setLoadState('ready'); })
    .catch(() => setLoadState('failed')), []);

  useEffect(() => { load(); }, [load]);

  const onPage = useRef(true);
  useEffect(() => { onPage.current = true; return () => { onPage.current = false; }; }, []);

  const f = (key) => ({ value: form[key], onChange: e => setForm(p => ({ ...p, [key]: e.target.value })) });

  async function addContact(e) {
    e.preventDefault();
    setAdding(true); setMsg('');
    try {
      const res = await addEmergencyContact({ ...form, inactivityDays: Number(form.inactivityDays) });
      setContacts(prev => [...prev, res]);
      setForm({ name: '', phone: '', relationship: '', inactivityDays: 5 });
      toast.success(tr('Contact added.'));
      setShowAddForm(false);
    } catch (err) {
      setMsg(err?.response?.data?.message || tr('Failed to add contact.'));
    } finally { setAdding(false); }
  }

  async function remove(contactId) {
    setRemoving(true);
    try {
      await deleteEmergencyContact(contactId);
      setContacts(prev => prev.filter(c => c.id !== contactId));
      setPendingRemove(null);
      toast.success(tr('Contact removed.'));
    } catch { toast.error(tr('Could not remove contact. Please try again.')); }
    finally { setRemoving(false); }
  }

  async function triggerSos() {
    setSosMsg('');
    const outcome = await sendNow();
    if (!onPage.current) {
      (outcome.ok ? toast.success : toast.error)(outcome.text, { duration: SOS_NOTICE_MS });
      return;
    }
    setSosSent(outcome.ok);
    setSosMsg(outcome.text);
  }

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)', fontFamily: SFText }}>
      <NavBar />

      <BlurFade delay={1}>
        <div style={{
          padding: 'clamp(32px, 7vw, 64px) 20px clamp(24px, 5vw, 48px)',
          textAlign: 'center',
        }}>
          <div style={{
            width: '64px',
            height: '64px',
            borderRadius: '16px',
            background: 'var(--canvas)',
            border: '1px solid var(--blue-soft)',
            margin: '0 auto 24px',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
          }}>
            <svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="var(--blue)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
              <path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/>
            </svg>
          </div>
          <h1 style={{
            fontSize: 'clamp(28px, 8vw, 48px)',
            fontWeight: 400,
            color: 'var(--ink)',
            fontFamily: 'var(--font-display)',
            letterSpacing: '-0.02em',
            marginBottom: '12px',
            lineHeight: 1.1,
          }}>
            {tr('Emergency Contacts')}
          </h1>
          <p style={{ fontSize: '17px', color: 'var(--ink-slate-2)', maxWidth: '420px', margin: '0 auto', lineHeight: 1.5 }}>
            {tr("We'll alert these people if you don't check in for several days.")}
          </p>
        </div>
      </BlurFade>

      {/* SOS mega-button */}
      <BlurFade delay={2}>
        <div style={{ padding: '32px 24px 0', maxWidth: '640px', margin: '0 auto' }}>
          <button
            onClick={triggerSos}
            disabled={sosSending}
            style={{
              display: 'block',
              width: '100%',
              background: sosSent ? 'var(--blue-deep)' : 'var(--red)',
              color: 'var(--canvas)',
              border: 'none',
              borderRadius: '9999px',
              height: '56px',
              fontSize: '17px',
              fontWeight: 600,
              fontFamily: SF,
              cursor: sosSending ? 'wait' : 'pointer',
              opacity: sosSending ? 0.7 : 1,
              letterSpacing: '0.3px',
              transition: 'background 0.2s',
            }}
          >
            {sosSending ? tr('Sending…') : sosSent ? tr('SOS Sent') : tr('SOS: Call All Contacts Now')}
          </button>
          {sosMsg && (
            <p role="alert" style={{
              textAlign: 'center',
              marginTop: '12px',
              fontSize: 'var(--text-sm)',
              fontWeight: 500,
              color: sosSent ? 'var(--blue-deep)' : 'var(--red)',
            }}>
              {sosMsg}
            </p>
          )}
        </div>
      </BlurFade>

      {/* Contacts section */}
      <div style={{ maxWidth: '640px', margin: '0 auto', padding: '32px 24px 60px' }}>

        {/* Section header */}
        <BlurFade delay={3}>
          <div style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            flexWrap: 'wrap',
            gap: '12px',
            marginBottom: '20px',
          }}>
            <h2 style={{
              fontSize: 'var(--text-lg)',
            }}>
              {tr('My Contacts')}
              {loadState === 'ready' && (
                <span style={{ fontSize: '16px', fontWeight: 400, color: 'var(--ink-3)', marginLeft: '8px' }}>
                  ({contacts.length}/3)
                </span>
              )}
            </h2>
            {loadState === 'ready' && contacts.length < 3 && (
              <button
                onClick={() => setShowAddForm(v => !v)}
                // Outlined, not filled: Save is this page's one filled button
                // (HCI rule 8); the audit found three filled blues competing.
                style={{
                  background: 'var(--canvas)',
                  color: 'var(--blue-deep)',
                  border: '1.5px solid var(--blue-soft)',
                  borderRadius: '9999px',
                  padding: '8px 20px',
                  minHeight: '44px',
                  fontSize: 'var(--text-sm)',
                  fontWeight: 600,
                  fontFamily: SFText,
                  cursor: 'pointer',
                  whiteSpace: 'nowrap',
                  flexShrink: 0,
                }}
              >
                {tr('+ Add Contact')}
              </button>
            )}
          </div>
        </BlurFade>

        {loadState === 'loading' && <p style={{ color: 'var(--ink-slate)' }}>{tr('Loading…')}</p>}
        {loadState === 'failed' && <LoadFailed onRetry={load} />}

        {/* Empty state */}
        {loadState === 'ready' && contacts.length === 0 && (
          <BlurFade delay={4}>
            <div style={{
              background: 'var(--canvas)',
              borderRadius: '18px',
              padding: '48px 24px',
              textAlign: 'center',
              marginBottom: '20px',
            }}>
              <div style={{
                width: '56px',
                height: '56px',
                borderRadius: '50%',
                background: 'rgba(204,0,0,0.08)',
                margin: '0 auto 16px',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
              }}>
                <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="var(--red)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                  <path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/>
                  <path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/>
                </svg>
              </div>
              <p style={{ fontSize: '16px', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px', fontFamily: SF }}>
                {tr('No contacts yet')}
              </p>
              <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)' }}>{tr('Add up to 3 people who care about you.')}</p>
            </div>
          </BlurFade>
        )}

        {/* Contact cards */}
        {contacts.map((c, i) => (
            <BlurFade key={c.id} delay={4 + i * 0.5}>
              <div style={{
                background: 'var(--canvas)',
                borderRadius: '18px',
                overflow: 'hidden',
                marginBottom: '14px',
                border: '1px solid var(--border)',
              }}>
                <div style={{ padding: '20px 24px' }}>
                  <div style={{ display: 'flex', alignItems: 'flex-start', gap: '16px' }}>
                    <Avatar name={c.name} size={52} />
                    <div style={{ flex: 1 }}>
                      <p style={{ fontSize: 'var(--text-base)', fontWeight: 600, color: 'var(--ink)', fontFamily: SF, marginBottom: '4px' }}>
                        {c.name}
                      </p>
                      {c.relationship && (
                        <p style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-3)', marginBottom: '6px' }}>
                          {c.relationship}
                        </p>
                      )}
                      <p style={{ fontSize: '16px', color: 'var(--ink)', fontWeight: 500, marginBottom: '2px' }}>
                        {c.phone}
                      </p>
                      <p style={{ fontSize: 'var(--text-xs)', color: 'var(--ink-4)' }}>
                        {tr('Alerts after {inactivityDays} inactive days', { inactivityDays: c.inactivityDays })}
                      </p>
                    </div>
                  </div>
                  <div style={{ display: 'flex', gap: '10px', marginTop: '16px' }}>
                    <a href={`tel:${c.phone}`} style={{
                      flex: 1,
                      background: 'var(--canvas)',
                      color: 'var(--blue-deep)',
                      border: '1.5px solid var(--blue-soft)',
                      borderRadius: '9999px',
                      padding: '10px 0',
                      fontSize: 'var(--text-sm)',
                      fontWeight: 600,
                      fontFamily: SFText,
                      cursor: 'pointer',
                      textDecoration: 'none',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                    }}>
                      {tr('Call Now')}
                    </a>
                    <button
                      onClick={() => setPendingRemove(c)}
                      style={{
                        flex: 1,
                        background: 'transparent',
                        color: 'var(--danger-ink)',
                        border: '1.5px solid var(--border)',
                        borderRadius: '9999px',
                        padding: '10px 0',
                        fontSize: 'var(--text-sm)',
                        fontWeight: 600,
                        fontFamily: SFText,
                        cursor: 'pointer',
                      }}
                    >
                      {tr('Remove')}
                    </button>
                  </div>
                </div>
              </div>
            </BlurFade>
        ))}

        {/* Add contact form */}
        {contacts.length < 3 && showAddForm && (
          <BlurFade delay={5}>
            <div style={{
              background: 'var(--canvas)',
              borderRadius: '18px',
              padding: '28px 24px',
              marginBottom: '20px',
            }}>
              <p style={{
                fontSize: 'var(--text-lg)',
                fontWeight: 600,
                color: 'var(--ink)',
                fontFamily: SF,
                marginBottom: '20px',
                letterSpacing: '-0.3px',
              }}>
                {tr('Add Contact')}
              </p>
              <form onSubmit={addContact} style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
                <div className="two-col-grid" style={{ gap: '12px' }}>
                  <div>
                    <label htmlFor="ec-name" style={{ display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>
                      {tr('Name')}
                    </label>
                    <SmoothInput id="ec-name" {...f('name')} className="field" placeholder={tr('Contact name')} required />
                  </div>
                  <div>
                    <label htmlFor="ec-phone" style={{ display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>
                      {tr('Phone')}
                    </label>
                    <SmoothInput id="ec-phone" type="tel" {...f('phone')} className="field" placeholder="+1 555 000 0000" required />
                  </div>
                </div>
                <div className="two-col-grid" style={{ gap: '12px' }}>
                  <div>
                    <label htmlFor="ec-relationship" style={{ display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>
                      {tr('Relationship')}
                    </label>
                    <SmoothInput id="ec-relationship" {...f('relationship')} className="field" placeholder={tr('Daughter, Doctor…')} />
                  </div>
                  <div>
                    <label htmlFor="ec-inactivity-days" style={{ display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>
                      {tr('Alert after (days)')}
                    </label>
                    <SmoothInput id="ec-inactivity-days" {...f('inactivityDays')} type="number" min={1} max={30} className="field" />
                  </div>
                </div>
                {msg && (
                  <p role="alert" style={{ fontSize: 'var(--text-sm)', color: 'var(--red)', fontWeight: 500 }}>
                    {msg}
                  </p>
                )}
                <div style={{ display: 'flex', gap: '10px' }}>
                  <button
                    type="submit"
                    disabled={adding}
                    style={{
                      flex: 1,
                      background: 'var(--action-fill)',
                      color: 'var(--action-ink)',
                      border: 'none',
                      borderRadius: '9999px',
                      padding: '12px 0',
                      fontSize: '16px',
                      fontWeight: 600,
                      fontFamily: SFText,
                      cursor: 'pointer',
                    }}
                  >
                    {adding ? tr('Adding…') : tr('Add Contact')}
                  </button>
                  <button
                    type="button"
                    onClick={() => setShowAddForm(false)}
                    style={{
                      flex: 1,
                      background: 'transparent',
                      color: 'var(--ink-3)',
                      border: '1.5px solid var(--border)',
                      borderRadius: '9999px',
                      padding: '12px 0',
                      fontSize: '16px',
                      fontWeight: 600,
                      fontFamily: SFText,
                      cursor: 'pointer',
                    }}
                  >
                    {tr('Cancel')}
                  </button>
                </div>
              </form>
            </div>
          </BlurFade>
        )}

      </div>

      <ConfirmDialog
        open={!!pendingRemove}
        danger
        title={pendingRemove?.name ? tr('Remove {name}?', { name: pendingRemove.name }) : tr('Remove this contact?')}
        message={tr('They will no longer be alerted if you trigger an SOS or go inactive. You can add them again later.')}
        confirmLabel={tr('Remove Contact')}
        cancelLabel={tr('Keep')}
        loading={removing}
        onConfirm={() => pendingRemove && remove(pendingRemove.id)}
        onCancel={() => setPendingRemove(null)}
      />
    </div>
  );
}
