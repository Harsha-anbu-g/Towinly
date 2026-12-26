import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { getMyProfile } from '../api/profile';
import { useAuth } from '../context/useAuth';
import { tr } from '../i18n';

/** The way to the log-in page. When an account is open in this browser it is named first, and only a press logs it out. */
export default function GoToLogIn({ style }) {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const [name, setName] = useState('');

  useEffect(() => {
    if (!user) return undefined;
    let left = false;
    getMyProfile().then((p) => { if (!left) setName(p?.name || p?.username || ''); }).catch(() => {});
    return () => { left = true; };
  }, [user]);

  if (!user) return <Link to="/login" style={style}>{tr('Go to log in →')}</Link>;
  return (
    <>
      <p style={{ color: 'var(--slate)', marginBottom: 16 }}>
        {name ? tr('{name} is logged in on this browser.', { name }) : tr('An account is already logged in on this browser.')}
      </p>
      <p style={{ marginBottom: 16 }}>
        <Link to="/dashboard" style={style}>{tr('Stay with this account')}</Link>
      </p>
      <button
        type="button"
        className="ghost-btn"
        style={{ minHeight: '44px' }}
        onClick={() => { logout(); navigate('/login', { replace: true }); }}
      >
        {tr('Log out and use another account')}
      </button>
    </>
  );
}
