import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Mail } from 'lucide-react';
import { requestPasswordReset } from '../api/auth';
import { friendlyAuthError } from '../lib/authError';
import SmoothInput from '../components/SmoothInput';
import { tr } from '../i18n';

export default function ForgotPassword() {
  const [email, setEmail] = useState('');
  const [sent, setSent] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  const submit = async (e) => {
    e.preventDefault();
    setLoading(true);
    setError('');
    try {
      await requestPasswordReset({ email });
      setSent(true);
    } catch (err) {
      setError(friendlyAuthError(err, tr('Something went wrong. Please try again.')));
    } finally {
      setLoading(false);
    }
  };

  const wrap = {
    maxWidth: 420, margin: '0 auto', padding: '64px 24px',
    fontFamily: `-apple-system, 'SF Pro Text', system-ui, sans-serif`, color: 'var(--ink-deep)',
  };
  const input = {
    width: '100%', padding: '12px 14px', fontSize: 17, borderRadius: 10,
    border: '1px solid var(--input-line)', boxSizing: 'border-box', marginBottom: 14,
  };
  const btn = {
    width: '100%', background: 'var(--action-fill)', color: 'var(--action-ink)', border: 'none',
    borderRadius: 10, padding: '12px', fontSize: 17, fontWeight: 600,
    cursor: loading ? 'default' : 'pointer', opacity: loading ? 0.6 : 1,
  };
  const linkStyle = { color: 'var(--blue-deep)', fontWeight: 600, textDecoration: 'underline', fontSize: 'var(--text-sm)' };

  if (sent) {
    return (
      <div style={{ ...wrap, textAlign: 'center' }}>
        <div style={{ marginBottom: 16 }}><Mail size={20} strokeWidth={1.75} aria-hidden="true" /></div>
        <h1 style={{ fontSize: 'var(--text-lg)', fontWeight: 400, marginBottom: 12 }}>{tr('Check your email')}</h1>
        <p style={{ color: 'var(--slate)', marginBottom: 24 }}>
          {tr("If an account exists for that email, we've sent a link to reset your password. Be sure to check your Spam folder.")}
        </p>
        <Link to="/login" style={linkStyle}>{tr('Back to log in')}</Link>
      </div>
    );
  }

  return (
    <div style={wrap}>
      <h1 style={{ fontSize: 'var(--text-lg)', fontWeight: 400, marginBottom: 8 }}>{tr('Reset your password')}</h1>
      <p style={{ color: 'var(--slate)', marginBottom: 24, fontSize: 16 }}>
        {tr("Enter your email and we'll send you a link to set a new password.")}
      </p>
      <form onSubmit={submit}>
        <label htmlFor="fp-email" style={{ display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: 8 }}>
          {tr('Email')}
        </label>
        <SmoothInput
          id="fp-email"
          type="email" required value={email}
          onChange={e => setEmail(e.target.value)}
          style={input}
        />
        {error && <p role="alert" style={{ color: 'var(--red-error)', fontSize: 'var(--text-sm)', margin: '0 0 12px' }}>{error}</p>}
        <button type="submit" disabled={loading} style={btn}>
          {loading ? tr('Sending…') : tr('Send reset link')}
        </button>
      </form>
      <p style={{ marginTop: 18, fontSize: 'var(--text-sm)' }}>
        <Link to="/login" style={linkStyle}>{tr('Back to log in')}</Link>
      </p>
    </div>
  );
}
