import { useState } from 'react';
import { useSearchParams, Link } from 'react-router-dom';
import { resetPassword } from '../api/auth';
import GoToLogIn from '../components/GoToLogIn';
import SmoothInput from '../components/SmoothInput';
import NoteCard from '../components/NoteCard';
import { tr } from '../i18n';

export default function ResetPassword() {
  const [params] = useSearchParams();
  const token = params.get('token');
  const [pw, setPw] = useState('');
  const [confirm, setConfirm] = useState('');
  const [error, setError] = useState('');
  const [done, setDone] = useState(false);
  const [loading, setLoading] = useState(false);
  const [unsure, setUnsure] = useState(false);

  const submit = async (e) => {
    e.preventDefault();
    setError('');
    if (pw.length < 8) { setError(tr('Password must be at least 8 characters')); return; }
    if (pw !== confirm) { setError(tr('Passwords do not match')); return; }
    setLoading(true);
    try {
      await resetPassword({ token, newPassword: pw });
      setDone(true);
    } catch (err) {
      if (!err?.response) setUnsure(true);
      if (unsure && err?.response?.data?.code === 'RESET_LINK') {
        setError(tr('This link does not work any more. Your new password may already be saved. Try to log in with it.'));
        return;
      }
      setError(err?.response?.data?.message || (err?.response?.status === 400
        ? tr('This reset link is invalid or has expired.')
        : tr('Could not reach Towinly. Please try again.')));
    } finally {
      setLoading(false);
    }
  };

  const input = {
    width: '100%', padding: '12px 14px', fontSize: 17, borderRadius: 10,
    border: '1px solid var(--input-line)', boxSizing: 'border-box', marginBottom: 14,
  };
  const btn = {
    width: '100%', background: 'var(--action-fill)', color: 'var(--action-ink)', border: 'none',
    borderRadius: 9999, padding: '12px', fontSize: 17, fontWeight: 600,
    cursor: loading ? 'default' : 'pointer', opacity: loading ? 0.6 : 1,
  };
  const linkStyle = { color: 'var(--blue-deep)', fontWeight: 600, textDecoration: 'underline', fontSize: 'var(--text-sm)' };
  const labelStyle = { display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600, color: 'var(--ink)', marginBottom: 8 };

  if (!token) {
    return (
      <NoteCard>
        <h1 className="page-title">{tr('Invalid link')}</h1>
        <p style={{ color: 'var(--slate)', marginBottom: 24 }}>{tr('This reset link is missing its token.')}</p>
        <Link to="/forgot-password" style={linkStyle}>{tr('Request a new link')}</Link>
      </NoteCard>
    );
  }

  if (done) {
    return (
      <NoteCard>
        <h1 className="page-title">{tr('Password updated')}</h1>
        <p style={{ color: 'var(--slate)', marginBottom: 24 }}>{tr('You can now log in with your new password.')}</p>
        <GoToLogIn style={linkStyle} />
      </NoteCard>
    );
  }

  return (
    <NoteCard>
      <h1 className="page-title">{tr('Choose a new password')}</h1>
      <form onSubmit={submit} style={{ marginTop: 16 }}>
        <label htmlFor="rp-pw" style={labelStyle}>{tr('New password (at least 8 characters)')}</label>
        <SmoothInput
          id="rp-pw"
          type="password" required value={pw}
          onChange={e => { setPw(e.target.value); setError(''); }}
          style={input}
        />
        <label htmlFor="rp-confirm" style={labelStyle}>{tr('Re-enter new password')}</label>
        <SmoothInput
          id="rp-confirm"
          type="password" required value={confirm}
          onChange={e => { setConfirm(e.target.value); setError(''); }}
          style={input}
        />
        {error && <p role="alert" style={{ color: 'var(--red-error)', fontSize: 14, marginBottom: 12 }}>{error}</p>}
        <button type="submit" disabled={loading} style={btn}>
          {loading ? tr('Saving…') : tr('Update password')}
        </button>
      </form>
      <p style={{ marginTop: 18, fontSize: 'var(--text-sm)' }}>
        <Link to="/login" style={linkStyle}>{tr('Back to log in')}</Link>
      </p>
    </NoteCard>
  );
}
