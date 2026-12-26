import { useState } from 'react';
import { useNavigate, useLocation, Link } from 'react-router-dom';
import { useAuth } from '../context/useAuth';
import { completeSignIn } from '../api/auth';
import SmoothInput from '../components/SmoothInput';
import { tr } from '../i18n';

const SF = '-apple-system, "SF Pro Text", system-ui, sans-serif';
const SFD = '-apple-system, "SF Pro Display", system-ui, sans-serif';
const BLUE = 'var(--blue)';
const BORDER = 'var(--blue-soft)';

const ROLES = [
  { value: 'ELDER', get label() { return tr('Elder'); }, get desc() { return tr('Looking for friends or help'); } },
  { value: 'HELPER', get label() { return tr('Helper'); }, get desc() { return tr('Want to help others'); } },
  { value: 'FAMILY', get label() { return tr('Family'); }, get desc() { return tr("You'll link to your parent inside the app after you sign up."); } },
];

export default function FinishSetup() {
  const { login } = useAuth();
  const navigate = useNavigate();
  const { state } = useLocation();

  const onboardingToken = state?.onboardingToken;
  const googleEmail = state?.email || '';
  const googleName = state?.name || '';

  const [role, setRole] = useState('');
  const [phone, setPhone] = useState('');
  const [username, setUsername] = useState('');
  const [error, setError] = useState('');
  const [fieldErrors, setFieldErrors] = useState({});
  const [loading, setLoading] = useState(false);

  // Guard: if someone navigates here directly without an onboarding token, send them to login
  if (!onboardingToken) {
    return (
      <div style={{
        display: 'flex', flexDirection: 'column', alignItems: 'center',
        justifyContent: 'center', height: '100%', padding: '40px 24px',
        fontFamily: SF, textAlign: 'center',
      }}>
        <p style={{ color: 'var(--ink-slate)', marginBottom: '20px' }}>
          {tr('This page is only accessible after signing in with Google.')}
        </p>
        <Link to="/login" style={{
          height: '44px', lineHeight: '44px', padding: '0 28px',
          background: BLUE, color: '#fff',
          borderRadius: '9999px', textDecoration: 'none',
          fontSize: '16px', fontFamily: SF,
        }}>
          {tr('Go to log in')}
        </Link>
      </div>
    );
  }

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');
    const errs = {};
    if (!role) errs.role = tr('First, who are you joining as?');
    if (!/^[a-z0-9_]{3,20}$/.test(username)) errs.username = tr('Username must be 3-20 characters: lowercase letters, numbers, underscores only');
    else if (!/[a-z]/.test(username)) errs.username = tr('Your username needs at least one letter.');
    const digits = phone.replace(/[\s()-]/g, '');
    if (!/^\+?[0-9]{10,15}$/.test(digits)) errs.phone = tr('Enter a valid phone number (10 to 15 digits)');
    if (Object.keys(errs).length) { setFieldErrors(errs); return; }
    setFieldErrors({});
    setLoading(true);
    try {
      const data = await completeSignIn({
        onboardingToken,
        role,
        phone: digits,
        username,
      });
      login(data.token);
      navigate('/profile', { replace: true });
    } catch (err) {
      setError(err?.response?.data?.message || tr('Something went wrong. Please try again.'));
    } finally {
      setLoading(false);
    }
  };

  return (
    <div style={{
      display: 'flex', flexDirection: 'column', alignItems: 'center',
      justifyContent: 'center', minHeight: '100%', padding: '40px 24px',
      background: 'var(--surface-pearl)', fontFamily: SF,
    }}>
      <div style={{
        width: '100%', maxWidth: '420px',
        background: 'var(--canvas)', borderRadius: '20px',
        padding: '40px 36px',
        border: `1px solid rgba(191,217,234,0.6)`,
      }}>
        {/* Logo */}
        <div style={{ display: 'flex', justifyContent: 'center', marginBottom: '24px' }}>
          <img src="/tortoise-logo-alpha.png" alt={tr('Towinly')} style={{ width: 48, height: 48, objectFit: 'contain' }} />
        </div>

        <h2 style={{
          fontFamily: 'var(--font-display)', fontSize: 'var(--text-xl)', fontWeight: 400,
          color: 'var(--ink)', textAlign: 'center', margin: '0 0 8px',
          letterSpacing: '-0.02em',
        }}>
          {tr('One last step')}
        </h2>
        <p style={{
          fontSize: '16px', color: 'var(--ink-3)', textAlign: 'center',
          margin: '0 0 28px', lineHeight: 1.5,
        }}>
          {googleName ? tr('Welcome, {name}', { name: googleName.split(' ')[0] }) + ' ' : ''}
          {tr('Tell us a little more to finish creating your account.')}
        </p>

        {googleEmail && (
          <div style={{
            background: 'var(--blue-wash)', border: `1px solid ${BORDER}`,
            borderRadius: '10px', padding: '10px 14px',
            fontSize: 'var(--text-sm)', color: 'var(--blue-deep)', marginBottom: '24px',
            textAlign: 'center',
          }}>
            {tr('Signing in as')}{' '}<strong>{googleEmail}</strong>
          </div>
        )}

        {error && (
          <div role="alert" style={{
            background: 'var(--red-tint)', border: '1px solid var(--red-line)',
            borderRadius: '11px', padding: '12px 16px',
            fontSize: 'var(--text-sm)', color: 'var(--red-error)', marginBottom: '20px',
          }}>
            {error}
          </div>
        )}

        <form onSubmit={handleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: '20px' }}>
          {/* Role picker */}
          <div>
            <span id="fs-role-label" style={{
              display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600,
              color: 'var(--ink)', marginBottom: '10px',
            }}>
              {tr('I am joining as')}
            </span>
            <div role="group" aria-labelledby="fs-role-label" style={{ display: 'grid', gridTemplateColumns: '1fr', gap: '10px' }}>
              {ROLES.map(({ value, label, desc }) => {
                const active = role === value;
                return (
                  <button key={value} type="button" aria-pressed={active} onClick={() => { setRole(value); setFieldErrors(f => ({ ...f, role: '' })); }}
                    style={{
                      padding: '14px 12px', borderRadius: '11px',
                      border: active ? `2px solid ${BLUE}` : '1.5px solid var(--border)',
                      background: active ? 'var(--blue-wash)' : 'var(--canvas)',
                      cursor: 'pointer', textAlign: 'left',
                      transition: 'background-color 0.15s ease-out, color 0.15s ease-out, border-color 0.15s ease-out',
                    }}>
                    <div style={{
                      fontSize: 'var(--text-sm)', fontWeight: 600,
                      color: active ? 'var(--blue-deep)' : 'var(--ink)', marginBottom: '4px',
                    }}>
                      {label}
                    </div>
                    <div style={{ fontSize: 'var(--text-xs)', color: active ? 'var(--blue-deep)' : 'var(--ink-4)', lineHeight: 1.3 }}>
                      {desc}
                    </div>
                  </button>
                );
              })}
            </div>
            {fieldErrors.role && <p role="alert" style={{ fontSize: 'var(--text-xs)', color: 'var(--red-error)', margin: '8px 0 0' }}>{fieldErrors.role}</p>}
          </div>

          {/* Username */}
          <div>
            <label htmlFor="fs-username" style={{ display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: '6px' }}>
              {tr('Username')}
            </label>
            <div style={{ position: 'relative' }}>
              <span style={{
                position: 'absolute', left: '14px', top: '50%', transform: 'translateY(-50%)',
                fontSize: '16px', color: 'var(--ink-4)', pointerEvents: 'none',
              }}>@</span>
              <SmoothInput
                id="fs-username"
                type="text" autoComplete="username" required
                aria-invalid={!!fieldErrors.username}
                aria-describedby={fieldErrors.username ? 'fs-username-error' : undefined}
                value={username}
                onChange={e => { setUsername(e.target.value.toLowerCase().replace(/[^a-z0-9_]/g, '')); setFieldErrors(f => ({ ...f, username: '' })); }}
                placeholder="your_username"
                className="field"
                style={{ borderColor: fieldErrors.username ? 'var(--red-soft)' : undefined, paddingLeft: '28px' }}
              />
            </div>
            {fieldErrors.username && <p id="fs-username-error" role="alert" style={{ fontSize: 'var(--text-xs)', color: 'var(--red-error)', marginTop: '4px' }}>{fieldErrors.username}</p>}
            <p style={{ fontSize: 'var(--text-xs)', color: 'var(--ink-4)', marginTop: '4px', lineHeight: 1.4 }}>
              {tr('3-20 characters. Visible to others on your profile.')}
            </p>
          </div>

          {/* Phone */}
          <div>
            <label htmlFor="fs-phone" style={{
              display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600,
              color: 'var(--ink)', marginBottom: '6px',
            }}>
              {tr('Phone number')}
            </label>
            <SmoothInput
              id="fs-phone"
              type="tel" autoComplete="tel" required
              aria-invalid={!!fieldErrors.phone}
              aria-describedby={fieldErrors.phone ? 'fs-phone-error' : undefined}
              value={phone}
              onChange={e => { setPhone(e.target.value); setFieldErrors(f => ({ ...f, phone: '' })); }}
              placeholder="+1 416 555 0123"
              className="field"
              style={{ borderColor: fieldErrors.phone ? 'var(--red-soft)' : undefined }}
            />
            {fieldErrors.phone && (
              <p id="fs-phone-error" role="alert" style={{ fontSize: 'var(--text-xs)', color: 'var(--red-error)', marginTop: '4px' }}>{fieldErrors.phone}</p>
            )}
            <p style={{ fontSize: 'var(--text-xs)', color: 'var(--ink-4)', marginTop: '4px', lineHeight: 1.4 }}>
              {tr('Only shared after both people reach the Phone Ready trust stage.')}
            </p>
          </div>

          <button
            type="submit"
            disabled={loading}
            style={{
              width: '100%', height: '48px',
              background: loading ? 'var(--blue-mid)' : BLUE,
              color: '#fff', border: 'none', borderRadius: '9999px',
              fontSize: '17px', fontWeight: 400,
              cursor: loading ? 'not-allowed' : 'pointer',
              fontFamily: SF, transition: 'background 0.15s',
            }}
          >
            {loading ? tr('Signing in…') : tr('Sign in')}
          </button>
        </form>
        <p style={{ textAlign: 'center', margin: '20px 0 0' }}>
          <Link to="/login" replace style={{ display: 'inline-block', padding: '12px 0', color: 'var(--blue-deep)', fontSize: 'var(--text-sm)' }}>
            {tr('Go to log in')}
          </Link>
        </p>
      </div>
    </div>
  );
}
