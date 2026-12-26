import { useState, useEffect, useId, useRef } from 'react';
import { useNavigate, useSearchParams, Link } from 'react-router-dom';
import { Eye, EyeOff } from 'lucide-react';
import { registerAccount } from '../api/auth';
import SiteFooter from '../components/SiteFooter';
import SmoothInput from '../components/SmoothInput';
import DemoAccounts from '../components/DemoAccounts';
import LegalDraftNotice from '../components/LegalDraftNotice';
import LegalSections from '../components/LegalSections';
import { termsSections, privacySections } from '../lib/legalCopy';
import { legalContactEmail } from '../lib/legalContact';
import { markGoogleStart } from '../lib/session';
import { clearSignUpDraft, keepSignUpDraft, signUpDraft } from '../lib/signUpDraft';
import { currentLanguage, tr } from '../i18n';
import emphasize from '../i18n/emphasize';
import LanguagePicker from '../components/LanguagePicker';

function LegalModal({ title, sections, onClose }) {
  const titleId = useId();
  const cardRef = useRef(null);
  const closeRef = useRef(null);
  useEffect(() => {
    const cameFrom = document.activeElement;
    closeRef.current?.focus();
    return () => cameFrom?.focus?.();
  }, []);
  useEffect(() => {
    const onKey = (e) => {
      if (e.key === 'Escape') onClose();
      if (e.key !== 'Tab') return;
      const stops = [...cardRef.current.querySelectorAll('a[href], button')];
      const at = stops.indexOf(document.activeElement) + (e.shiftKey ? -1 : 1);
      e.preventDefault();
      stops.at(at % stops.length)?.focus();
    };
    window.addEventListener('keydown', onKey);
    const prev = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    return () => { window.removeEventListener('keydown', onKey); document.body.style.overflow = prev; };
  }, [onClose]);
  return (
    <div
      onClick={onClose}
      style={{
        position: 'fixed', inset: 0, zIndex: 'var(--z-modal)',
        background: 'rgba(20,55,80,0.45)',
        display: 'flex', alignItems: 'center', justifyContent: 'center',
        padding: '24px',
      }}
    >
      <div
        ref={cardRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        onClick={e => e.stopPropagation()}
        style={{
          background: 'var(--canvas)', borderRadius: '18px',
          maxWidth: '640px', width: '100%', maxHeight: '85vh',
          display: 'flex', flexDirection: 'column',
          border: '1px solid var(--border)',
          fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif',
        }}
      >
        <div style={{
          padding: '24px 32px', borderBottom: '1px solid var(--border)',
          display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '16px',
        }}>
          <h3 id={titleId} style={{
            margin: 0, fontSize: 'var(--text-lg)', fontWeight: 400, color: 'var(--ink)',
            fontFamily: 'var(--font-display)',
            letterSpacing: '-0.02em',
          }}>{title}</h3>
          <button
            ref={closeRef}
            type="button"
            onClick={onClose}
            aria-label={tr('Close')}
            style={{
              width: '32px', height: '32px', borderRadius: '50%',
              border: '1px solid var(--border)', background: 'var(--canvas)',
              cursor: 'pointer', display: 'flex', alignItems: 'center', justifyContent: 'center',
              fontSize: 'var(--text-base)', color: 'var(--ink-3)',
            }}
          >×</button>
        </div>
        <div style={{ padding: '20px 32px 28px', overflowY: 'auto' }}>
          <LegalDraftNotice />
          <LegalSections sections={sections} compact />
        </div>
        <div style={{
          padding: '16px 32px', borderTop: '1px solid var(--border)',
          display: 'flex', justifyContent: 'flex-end',
        }}>
          <button
            onClick={onClose}
            style={{
              height: '44px', padding: '0 22px',
              background: 'var(--action-fill)', color: 'var(--action-ink)',
              border: 'none', borderRadius: '9999px',
              fontSize: 'var(--text-sm)', fontWeight: 600, cursor: 'pointer',
              fontFamily: 'inherit',
            }}
          >
            {tr('Close')}
          </button>
        </div>
      </div>
    </div>
  );
}

function HeroPanel() {
  return (
    <div className="auth-hero" style={{
      position: 'relative',
      overflow: 'hidden',
      display: 'flex',
      flexDirection: 'column',
      justifyContent: 'flex-start',
      padding: '52px 48px',
      background: 'var(--surface-2)',
    }}>
      {/* Hero photo: the same handshake as Login, so both pages share one picture */}
      <img
        src="/image3.jpg"
        alt={tr('A handshake between an elder and a younger person')}
        draggable="false"
        onDragStart={e => e.preventDefault()}
        style={{
          position: 'absolute', inset: 0, width: '100%', height: '100%',
          objectFit: 'cover', objectPosition: 'center 15%', zIndex: 0,
          userSelect: 'none', WebkitUserDrag: 'none',
        }}
      />

      {/* Soft readability wash — identical to Login's, same brightness */}
      <div style={{
        position: 'absolute', inset: 0, zIndex: 1,
        background:
          'linear-gradient(to bottom, rgba(24,26,25,0.55) 0%, rgba(24,26,25,0.12) 40%, rgba(24,26,25,0.12) 60%, rgba(24,26,25,0.6) 100%)',
      }} />

      {/* Turtle logo + wordmark top-left — back to the landing story */}
      <Link to="/" style={{
        position: 'absolute', top: '32px', left: '48px', zIndex: 2,
        display: 'flex', alignItems: 'center', gap: '10px',
        textDecoration: 'none',
        minHeight: '44px', // elderly-first tap-target floor
      }}>
        <span style={{
          width: 42, height: 42, borderRadius: '12px', background: '#ffffff',
          display: 'flex', alignItems: 'center', justifyContent: 'center',
          border: '1px solid rgba(24,26,25,0.08)',
          flexShrink: 0,
        }}>
          <img src="/tortoise-logo-alpha.png" alt={tr('Towinly logo')} style={{ width: 26, height: 26, objectFit: 'contain' }} />
        </span>
        <p style={{
          fontSize: '21px', fontWeight: 600, color: '#ffffff', letterSpacing: '-0.374px',
          fontFamily: '-apple-system, "SF Pro Display", system-ui, sans-serif',
          margin: 0,
        }}>{tr('Towinly')}</p>
      </Link>

      {/* Content — pushed below logo, matches the Login hero treatment */}
      <div style={{ position: 'relative', zIndex: 2, marginTop: '44px' }}>
        <span style={{
          display: 'inline-block', marginBottom: '14px',
          background: 'rgba(255,255,255,0.16)',
          border: '1px solid rgba(255,255,255,0.35)', borderRadius: '9999px',
          padding: '7px 18px', fontSize: 'var(--text-xs)', fontWeight: 600,
          letterSpacing: '0.4px', color: '#fff',
          fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif',
        }}>
          {tr('It takes two To Win.')}
        </span>
        <h1 style={{
          fontFamily: 'var(--font-display)',
          fontSize: 'var(--text-3xl)', lineHeight: 1.12, color: '#fff',
          marginBottom: '16px', letterSpacing: '-0.02em', fontWeight: 400,
        }}>
          {tr('Your community')}<br />{tr('is waiting for you.')}
        </h1>
        <p style={{
          fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif',
          fontSize: '17px', color: 'rgba(255,255,255,0.94)', maxWidth: '420px',
          lineHeight: 1.55, margin: 0,
        }}>
          {tr('Join elders and helpers building real, trusted connections every day.')}
        </p>
      </div>

      {/* Feature bullets: at the foot of the photo, under the hands, on the darker wash */}
      <div style={{ position: 'absolute', left: '48px', right: '48px', bottom: '96px', zIndex: 2 }}>
        <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
          {[tr('Free to join, no credit card'), tr('Phone and ID checks you can see'), tr('Your data stays private')].map((text) => (
            <div key={text} style={{ display: 'flex', alignItems: 'center', gap: '10px' }}>
              <div style={{
                width: '20px', height: '20px', borderRadius: '50%', flexShrink: 0,
                background: 'rgba(255,255,255,0.22)',
                border: '1px solid rgba(255,255,255,0.4)',
                display: 'flex', alignItems: 'center', justifyContent: 'center',
              }}>
                <svg width="10" height="8" viewBox="0 0 7 5" fill="none">
                  <path d="M1 2.5L2.8 4L6 1" stroke="white" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round"/>
                </svg>
              </div>
              <span style={{
                fontSize: 'var(--text-sm)', color: 'rgba(255,255,255,0.94)',
                fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif',
              }}>{text}</span>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}

const BACKEND_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080/api').replace(/\/api$/, '');

function GoogleButton() {
  const SF = '-apple-system, "SF Pro Text", system-ui, sans-serif';
  return (
    <a
      href={`${BACKEND_URL}/oauth2/authorization/google`}
      onClick={markGoogleStart}
      onAuxClick={markGoogleStart}
      style={{
        display: 'flex', alignItems: 'center', justifyContent: 'center', gap: '10px',
        width: '100%', height: '48px',
        background: 'var(--canvas)', border: '1.5px solid var(--border)',
        borderRadius: '9999px', textDecoration: 'none',
        fontSize: '16px', fontWeight: 500, color: 'var(--ink)',
        fontFamily: SF, cursor: 'pointer',
        transition: 'border-color 0.15s',
      }}
      onMouseEnter={e => { e.currentTarget.style.borderColor = 'var(--blue)'; }}
      onMouseLeave={e => { e.currentTarget.style.borderColor = 'var(--border)'; }}
    >
      <svg width="20" height="20" viewBox="0 0 48 48">
        <path fill="#FFC107" d="M43.6 20.1H42V20H24v8h11.3C33.7 32.7 29.3 36 24 36c-6.6 0-12-5.4-12-12s5.4-12 12-12c3.1 0 5.8 1.1 7.9 3l5.7-5.7C34.1 6.5 29.3 4 24 4 12.9 4 4 12.9 4 24s8.9 20 20 20 20-8.9 20-20c0-1.3-.1-2.7-.4-3.9z"/>
        <path fill="#FF3D00" d="M6.3 14.7l6.6 4.8C14.7 15.4 19 12 24 12c3.1 0 5.8 1.1 7.9 3l5.7-5.7C34.1 6.5 29.3 4 24 4 16.3 4 9.7 8.3 6.3 14.7z"/>
        <path fill="#4CAF50" d="M24 44c5.2 0 9.9-1.9 13.5-5.1l-6.2-5.2C29.4 35.5 26.8 36 24 36c-5.2 0-9.7-3.3-11.3-8H6.5C9.9 35.7 16.4 44 24 44z"/>
        <path fill="#1976D2" d="M43.6 20.1H42V20H24v8h11.3c-.8 2.2-2.2 4.1-4.1 5.6l6.2 5.2C41 36.2 44 30.5 44 24c0-1.3-.1-2.7-.4-3.9z"/>
      </svg>
      {tr('Sign up with Google')}
    </a>
  );
}

const pwdStrength = (p) => {
  if (!p) return 0;
  let s = 0;
  if (p.length >= 8) s++;
  if (/[A-Z]/.test(p)) s++;
  if (/[0-9]/.test(p)) s++;
  if (/[^a-zA-Z0-9]/.test(p)) s++;
  return s;
};

// Roles a link may preset with ?role= (the landing page's role buttons).
const PRESET_ROLES = ['ELDER', 'HELPER', 'FAMILY'];

export default function Register() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const presetRole = searchParams.get('role');
  const [form, setForm] = useState(() => ({
    username: signUpDraft()?.username ?? '', email: signUpDraft()?.email ?? '', password: '',
    role: signUpDraft()?.role || (PRESET_ROLES.includes(presetRole) ? presetRole : ''),
  }));
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);
  const [agreed, setAgreed] = useState(() => signUpDraft()?.agreed ?? false);
  useEffect(() => {
    keepSignUpDraft({ username: form.username, email: form.email, role: form.role, agreed });
  }, [form, agreed]);
  // Changing the language draws the whole site again, so only a real departure forgets the fields.
  useEffect(() => {
    const language = currentLanguage();
    return () => { if (currentLanguage() === language) clearSignUpDraft(); };
  }, []);
  // The submit stays disabled until the terms box is ticked; say so under it.
  const showWhyDisabled = !agreed && !loading;
  const [fieldErrors, setFieldErrors] = useState({});
  const [legalOpen, setLegalOpen] = useState(null);
  const [showPwd, setShowPwd] = useState(false);
  const eyeBtn = {
    position: 'absolute', right: '2px', top: '50%', transform: 'translateY(-50%)',
    background: 'none', border: 'none', cursor: 'pointer',
    minWidth: '44px', minHeight: '44px',
    color: 'var(--ink-3)', display: 'flex', alignItems: 'center', justifyContent: 'center',
  };

  const linkBtn = {
    color: 'var(--blue-deep)', background: 'none', border: 'none',
    // 44px-tall hit area without changing the visual inline-link look
    padding: '12px 0', margin: '-12px 0',
    cursor: 'pointer', font: 'inherit', textDecoration: 'underline',
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setLoading(true);
    setError('');
    const errs = {};
    if (!/^[a-z0-9_]{3,20}$/.test(form.username)) errs.username = tr('Username must be 3-20 characters: lowercase letters, numbers, underscores only');
    else if (!/[a-z]/.test(form.username)) errs.username = tr('Your username needs at least one letter.');
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email)) errs.email = tr('Enter a valid email address');
    if (form.password.length < 8) errs.password = tr('Password must be at least 8 characters');
    if (!form.role) errs.role = tr('First, who are you joining as?');
    if (Object.keys(errs).length) { setFieldErrors(errs); setLoading(false); return; }
    setFieldErrors({});
    try {
      const { username, email, password, role } = form;
      // No account is created yet — the backend holds the signup until the user
      // opens the email link. So we don't log in here; we send them to check email.
      await registerAccount({ username, email, password, role });
      navigate('/check-email', { replace: true, state: { email } });
    } catch (err) {
      setError(err.response
        ? err.response.data?.message || tr('Registration failed. Please try again.')
        : tr('Could not reach Towinly. Please try again.'));
    } finally {
      setLoading(false);
    }
  };

  const ROLES = [
    { value: 'ELDER', label: tr('Elder') },
    { value: 'HELPER', label: tr('Helper') },
    { value: 'FAMILY', label: tr('Family') },
  ];

  return (
    <div className="auth-shell">
      <HeroPanel />

      {/* Right panel */}
      <div className="auth-form" style={{ flexDirection: 'column', paddingBottom: 0 }}>
        <div style={{ flex: 1, display: 'flex', alignItems: 'center', justifyContent: 'center', width: '100%', minHeight: 0 }}>
        <div style={{ width: '100%', maxWidth: '420px' }}>
          <LanguagePicker style={{ marginBottom: '24px' }} />

          <DemoAccounts />

          {/* Form card — same shell as Login */}
          <div className="auth-card" style={{
            background: 'var(--canvas)',
            borderRadius: '18px',
            padding: '24px 28px',
            border: '1px solid var(--border)',
          }}>
            {/* Log in / Create account switcher */}
            <div role="tablist" style={{ display: 'flex', gap: '6px', background: 'var(--surface-2)', borderRadius: '9999px', padding: '5px', marginBottom: '16px' }}>
              <button type="button" role="tab" aria-selected="false" onClick={() => navigate('/login')} style={{
                flex: 1, minHeight: '44px', lineHeight: 1.3, border: 'none', borderRadius: '9999px',
                fontSize: 'var(--text-sm)', fontWeight: 600, cursor: 'pointer', fontFamily: 'inherit',
                background: 'transparent', color: 'var(--ink-3)',
              }}>{tr('Log in')}</button>
              <button type="button" role="tab" aria-selected="true" style={{
                flex: 1, minHeight: '44px', lineHeight: 1.3, border: 'none', borderRadius: '9999px',
                fontSize: 'var(--text-sm)', fontWeight: 600, cursor: 'default', fontFamily: 'inherit',
                background: 'var(--seg-active)', color: 'var(--blue-deep)',
              }}>{tr('Create account')}</button>
            </div>

            {/* The switcher already names the page; the heading stays for screen readers */}
            <h2 className="sr-only">{tr('Join Towinly.')}</h2>

            {/* Google sign-up — the easiest path, especially for new users */}
            <GoogleButton />

            {/* Divider */}
            <div style={{ display: 'flex', alignItems: 'center', gap: '12px', margin: '16px 0' }}>
              <div style={{ flex: 1, height: '1px', background: 'var(--border)' }} />
              <span style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-4)', fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif' }}>{tr('or sign up with username')}</span>
              <div style={{ flex: 1, height: '1px', background: 'var(--border)' }} />
            </div>

            {/* Role choice: one row of three, the same three doors as the front page */}
            <div style={{ marginBottom: '16px' }}>
              <span id="register-role-label" style={{
                display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600,
                color: 'var(--ink)', marginBottom: '8px',
                fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif',
              }}>
                {tr('First, who are you joining as?')}
              </span>
              <div role="group" aria-labelledby="register-role-label" style={{ display: 'flex', flexWrap: 'wrap', gap: '8px' }}>
                {ROLES.map(({ value, label }) => {
                  const active = form.role === value;
                  return (
                    <button key={value} type="button" aria-pressed={active} onClick={() => { setForm({ ...form, role: value }); setFieldErrors(errs => ({ ...errs, role: undefined })); }}
                      style={{
                        flex: 1, minHeight: '44px', padding: '0 8px', borderRadius: '9999px',
                        border: active ? '2px solid var(--blue)' : '1.5px solid var(--border)',
                        background: active ? 'var(--blue-wash)' : 'var(--canvas)',
                        color: active ? 'var(--blue-deep)' : 'var(--ink)',
                        fontSize: 'var(--text-sm)', fontWeight: 600, cursor: 'pointer',
                        fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif',
                        transition: 'background-color 0.15s ease-out, color 0.15s ease-out, border-color 0.15s ease-out',
                      }}>
                      {label}
                    </button>
                  );
                })}
              </div>
              {fieldErrors.role && <p role="alert" style={{ fontSize: 'var(--text-xs)', color: 'var(--red-error)', margin: '8px 0 0', fontFamily: 'inherit' }}>{fieldErrors.role}</p>}
              {form.role === 'FAMILY' && (
                <p style={{ fontSize: 'var(--text-xs)', color: 'var(--ink-slate)', margin: '8px 0 0', lineHeight: 1.4, fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif' }}>
                  {tr("You'll link to your parent inside the app after you sign up.")}
                </p>
              )}
            </div>

            {/* Error state */}
            {error && (
              <div role="alert" style={{
                background: 'var(--red-tint)', border: '1px solid var(--red-line)',
                borderRadius: '11px', padding: '12px 16px',
                fontSize: 'var(--text-sm)', color: 'var(--red-error)', marginBottom: '20px',
                fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif',
              }}>
                {error}
              </div>
            )}

            <form onSubmit={handleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: '14px' }}>
              {/* Username */}
              <div>
                <label htmlFor="register-username" style={{
                  display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600,
                  color: 'var(--ink)', marginBottom: '6px',
                  fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif',
                }}>
                  {tr('Username')}
                </label>
                <SmoothInput
                  id="register-username"
                  type="text" autoComplete="username" required
                  aria-invalid={!!fieldErrors.username}
                  aria-describedby={fieldErrors.username ? 'register-username-error' : undefined}
                  className="field"
                  value={form.username}
                  onChange={e => { setForm({ ...form, username: e.target.value.toLowerCase().replace(/[^a-z0-9_]/g, '') }); setFieldErrors(f => ({ ...f, username: '' })); }}
                  style={{ borderColor: fieldErrors.username ? 'var(--red-soft)' : undefined }}
                />
                {fieldErrors.username && <p id="register-username-error" role="alert" style={{ fontSize: 'var(--text-xs)', color: 'var(--red-error)', marginTop: '4px', fontFamily: 'inherit' }}>{fieldErrors.username}</p>}
              </div>

              {/* Email */}
              <div>
                <label htmlFor="register-email" style={{
                  display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600,
                  color: 'var(--ink)', marginBottom: '6px',
                  fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif',
                }}>
                  {tr('Email')}
                </label>
                <SmoothInput
                  id="register-email"
                  type="email" autoComplete="email" required
                  aria-invalid={!!fieldErrors.email}
                  aria-describedby={fieldErrors.email ? 'register-email-error' : undefined}
                  className="field"
                  value={form.email}
                  onChange={e => { setForm({ ...form, email: e.target.value }); setFieldErrors(f => ({ ...f, email: '' })); }}
                  style={{ borderColor: fieldErrors.email ? 'var(--red-soft)' : undefined }}
                />
                {fieldErrors.email && <p id="register-email-error" role="alert" style={{ fontSize: 'var(--text-xs)', color: 'var(--red-error)', marginTop: '4px', fontFamily: 'inherit' }}>{fieldErrors.email}</p>}
              </div>

              {/* Password */}
              <div>
                <label htmlFor="register-password" style={{
                  display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600,
                  color: 'var(--ink)', marginBottom: '6px',
                  fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif',
                }}>
                  {tr('Password')}
                </label>
                <div style={{ position: 'relative' }}>
                  <SmoothInput
                    id="register-password"
                    type={showPwd ? 'text' : 'password'} autoComplete="new-password" required
                    aria-invalid={!!fieldErrors.password}
                    aria-describedby={fieldErrors.password ? 'register-password-error' : undefined}
                    className="field"
                    value={form.password}
                    onChange={e => { setForm({ ...form, password: e.target.value }); setFieldErrors(f => ({ ...f, password: '' })); }}
                    style={{ borderColor: fieldErrors.password ? 'var(--red-soft)' : undefined, paddingRight: '44px' }}
                  />
                  <button type="button" onClick={() => setShowPwd(v => !v)}
                    aria-label={showPwd ? tr('Hide password') : tr('Show password')} style={eyeBtn}>
                    {showPwd ? <EyeOff size={18} /> : <Eye size={18} />}
                  </button>
                </div>
                {fieldErrors.password && <p id="register-password-error" role="alert" style={{ fontSize: 'var(--text-xs)', color: 'var(--red-error)', marginTop: '4px', fontFamily: 'inherit' }}>{fieldErrors.password}</p>}
                {form.password && (
                  <div style={{ marginTop: '6px', display: 'flex', gap: '4px', alignItems: 'center' }}>
                    {[1,2,3,4].map(i => (
                      <div key={i} style={{
                        flex: 1, height: '3px', borderRadius: '9999px',
                        background: i <= pwdStrength(form.password)
                          ? ['var(--red-error)','var(--amber)','var(--blue)','var(--blue)'][pwdStrength(form.password)-1]
                          : 'var(--border)',
                        transition: 'background 0.2s',
                      }} />
                    ))}
                    <span style={{ fontSize: '13px', color: 'var(--ink-3)', marginLeft: '6px', fontFamily: 'inherit' }}>
                      {['', tr('Weak'), tr('Fair'), tr('Good'), tr('Strong')][pwdStrength(form.password)]}
                    </span>
                  </div>
                )}
              </div>

              {/* Terms checkbox */}
              <label style={{
                display: 'flex', alignItems: 'center', gap: '10px',
                cursor: 'pointer', minHeight: '44px',
              }}>
                <input
                  type="checkbox"
                  checked={agreed}
                  onChange={e => setAgreed(e.target.checked)}
                  style={{ width: '22px', height: '22px', accentColor: 'var(--blue)', flexShrink: 0 }}
                />
                <span style={{
                  fontSize: 'var(--text-sm)', color: 'var(--ink-3)', lineHeight: 1.5,
                  fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif',
                }}>
                  {emphasize(tr('I agree to the *Terms of Service* and the *Privacy Policy*'), (part, i) => (
                    <button type="button" onClick={() => setLegalOpen(i === 0 ? 'terms' : 'privacy')} style={linkBtn}>{part}</button>
                  ))}
                </span>
              </label>

              {/* Blue pill Sign In button. While disabled, the label switches to
                  --ink-2 (white on --blue-soft was 1.47:1) and, until the terms box
                  is ticked, a line underneath says what is missing. */}
              <div>
                <button
                  type="submit"
                  disabled={loading || !agreed}
                  aria-describedby={showWhyDisabled ? 'register-why-disabled' : undefined}
                  style={{
                    width: '100%', height: '48px',
                    background: loading || !agreed ? 'var(--blue-soft)' : 'var(--blue)',
                    color: loading || !agreed ? 'var(--ink-2)' : '#ffffff',
                    border: 'none', borderRadius: '9999px',
                    fontSize: '17px', fontWeight: 400,
                    cursor: loading || !agreed ? 'not-allowed' : 'pointer',
                    fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif',
                    marginTop: '4px',
                    transition: 'background 0.15s',
                  }}
                >
                  {loading ? tr('Creating account…') : tr('Create Account')}
                </button>
                {showWhyDisabled && (
                  <p id="register-why-disabled" style={{ fontSize: 'var(--text-xs)', color: 'var(--ink-4)', marginTop: '4px', fontFamily: '-apple-system, "SF Pro Text", system-ui, sans-serif' }}>
                    {tr('Tick the box above to agree to the terms first.')}
                  </p>
                )}
              </div>
            </form>
          </div>

        </div>
        </div>
        <SiteFooter style={{ marginTop: 'auto' }} />
      </div>

      {/* The same words as /terms and /privacy, from lib/legalCopy.js — what somebody agrees
          to here and what they can look up later must never be two different documents. */}
      {legalOpen === 'terms' && (
        <LegalModal title={tr('Terms of Service')} sections={termsSections(legalContactEmail())} onClose={() => setLegalOpen(null)} />
      )}
      {legalOpen === 'privacy' && (
        <LegalModal title={tr('Privacy Policy')} sections={privacySections(legalContactEmail())} onClose={() => setLegalOpen(null)} />
      )}
    </div>
  );
}
