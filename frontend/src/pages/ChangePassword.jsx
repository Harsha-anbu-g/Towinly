import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import NavBar from '../components/NavBar';
import BlurFade from '../components/magic/BlurFade';
import { getMyProfile } from '../api/profile';
import { setFirstPassword, changePassword } from '../api/auth';
import LoadFailed from '../components/LoadFailed';
import SmoothInput from '../components/SmoothInput';
import { useAuth } from '../context/useAuth';
import { tr } from '../i18n';

const SF = `-apple-system, 'SF Pro Display', system-ui, sans-serif`;
const SFText = `-apple-system, 'SF Pro Text', system-ui, sans-serif`;
const LINK = 'var(--blue-deep)';

const labelStyle = {
  display: 'block', fontSize: 'var(--text-sm)', fontWeight: 600,
  color: 'var(--ink-3)', marginBottom: '6px',
};
const inputStyle = { width: '100%', boxSizing: 'border-box' };

export default function ChangePassword() {
  const navigate = useNavigate();
  const { login } = useAuth();
  const [pw, setPw] = useState({ current: '', next: '', confirm: '' });
  const [saving, setSaving] = useState(false);
  const [msg, setMsg] = useState('');
  const [done, setDone] = useState(false);
  // null while loading; false = Google-only account setting its first password
  const [hasPassword, setHasPassword] = useState(null);
  const [failed, setFailed] = useState(false);

  const load = () => getMyProfile()
    .then(r => { setHasPassword(r.hasPassword !== false); setFailed(false); })
    .catch(() => setFailed(true));
  useEffect(() => { load(); }, []);

  const settingFirst = hasPassword === false;

  async function submit(e) {
    e.preventDefault(); setMsg('');
    if (pw.next.length < 8) { setMsg(tr('New password must be at least 8 characters.')); return; }
    if (pw.next !== pw.confirm) { setMsg(tr('New passwords do not match.')); return; }
    setSaving(true);
    try {
      if (settingFirst) {
        await setFirstPassword({ newPassword: pw.next });
      } else {
        const session = await changePassword({ currentPassword: pw.current, newPassword: pw.next });
        if (session?.token) login(session.token);
      }
      setDone(true);
      setPw({ current: '', next: '', confirm: '' });
    } catch (err) {
      if (!err?.response && settingFirst) {
        // The answer got lost, so ask whether the password is there now.
        const mine = await getMyProfile().catch(() => null);
        if (mine?.hasPassword) { setDone(true); setPw({ current: '', next: '', confirm: '' }); }
        else setMsg(mine ? tr('Could not reach Towinly. Please try again.') : tr('We could not tell if that was saved. Check your connection and try again.'));
        return;
      }
      if (!err?.response) {
        setMsg(tr('We could not tell if that was saved. When you next log in, try your new password first, then your old one.'));
        return;
      }
      setMsg(err?.response?.data?.message || (settingFirst ? tr('Could not set password.') : tr('Could not change password.')));
    } finally { setSaving(false); }
  }

  return (
    <div style={{ minHeight: '100svh', background: 'var(--surface-pearl)', fontFamily: SFText }}>
      <NavBar />
      <div className="page">

        <button type="button" className="page-back" onClick={() => navigate('/profile')}>{tr('Back to profile')}</button>

        {failed && <LoadFailed onRetry={load} />}
        {!failed && hasPassword !== null && (
        <BlurFade delay={1}>
          <h1 className="page-title">
            {settingFirst ? tr('Set a Password') : tr('Change Password')}
          </h1>
          <p className="page-lead">
            {settingFirst
              ? tr('Choose a password so you can also sign in with your username. Signing in with Google will keep working.')
              : tr('Enter your current password, then choose a new one.')}
          </p>
          <div style={{ background: 'var(--canvas)', borderRadius: '18px', padding: '28px', border: '1px solid var(--border)' }}>
            {done ? (
              <div>
                <p style={{ fontSize: '16px', color: 'var(--green-deep)', fontWeight: 600, marginBottom: '20px' }}>
                  {settingFirst
                    ? tr('Password set. Next time you can sign in with your username and password, or with Google.')
                    : tr('Password changed. You can use your new password next time you sign in.')}
                </p>
                <button onClick={() => navigate('/profile')} className="primary-btn" style={{ fontSize: '16px' }}>
                  {tr('Back to profile')}
                </button>
              </div>
            ) : (
              <form onSubmit={submit} style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
                <div className="fields">
                {!settingFirst && (
                  <div>
                    <label htmlFor="cp-current" style={labelStyle}>{tr('Current password')}</label>
                    <SmoothInput id="cp-current" type="password" autoComplete="current-password" value={pw.current}
                      onChange={e => setPw(p => ({ ...p, current: e.target.value }))}
                      placeholder={tr('Your current password')} className="field" required style={inputStyle} />
                  </div>
                )}
                <div>
                  <label htmlFor="cp-new" style={labelStyle}>{tr('New password')}</label>
                  <SmoothInput id="cp-new" type="password" autoComplete="new-password" value={pw.next}
                    onChange={e => setPw(p => ({ ...p, next: e.target.value }))}
                    placeholder={tr('At least 8 characters')} className="field" required style={inputStyle} />
                </div>
                <div>
                  <label htmlFor="cp-confirm" style={labelStyle}>{tr('Confirm new password')}</label>
                  <SmoothInput id="cp-confirm" type="password" autoComplete="new-password" value={pw.confirm}
                    onChange={e => setPw(p => ({ ...p, confirm: e.target.value }))}
                    placeholder={tr('Type it again')} className="field" required style={inputStyle} />
                </div>
                </div>
                {msg && (
                  <p role="alert" style={{ fontSize: 'var(--text-sm)', color: 'var(--ink-slate)', fontWeight: 500, margin: 0 }}>
                    {msg}
                  </p>
                )}
                <button type="submit" disabled={saving} className="primary-btn btn-cap" style={{ fontSize: '16px', marginTop: '4px' }}>
                  {saving ? tr('Saving…') : settingFirst ? tr('Set password') : tr('Change password')}
                </button>
              </form>
            )}
          </div>
        </BlurFade>
        )}
      </div>
    </div>
  );
}
